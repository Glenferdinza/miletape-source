package id.jejak.lari;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.UiModeManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.*;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
    private static final double[] TARGETS = {0, 3000, 5000, 10000, 0};
    private static final int INTERVAL = 4, PLAN = 5, CUSTOM = 6;
    private final Handler h = new Handler(Looper.getMainLooper());
    SharedPreferences pref;
    FrameLayout root, toastBox;
    private FrameLayout page;
    private YtUi yt;
    private LinearLayout tabs;
    int tab, topIn, botIn;
    boolean shown;
    private boolean askedResume, overlayAsked;
    private Voice test;

    // Tab Musik dan baris musik di layar lari
    private BaseAdapter songList;
    private TextView rSong;
    private ImageView rPlay;
    private boolean extMusic;
    int musicMode = 2;                         // 0 lagu di HP, 1 katalog terbuka, 2 jelajah, 3 koleksi
    private String musicSrc = "all", musicQuery = "", musicError;
    private MusicCatalog.Feed musicFeed;
    private boolean musicLoading;
    private final java.util.concurrent.ExecutorService netPool = java.util.concurrent.Executors.newFixedThreadPool(3);

    // Tambahan layar lari
    private TextView rHome, rGhost, rSaver, countView;
    private MapView homeMap, rMap;
    private View homePanel, rPanel;
    private LinearLayout rRun, rStop;
    private double lastLat = Double.NaN, lastLon;
    private float lastAcc;
    private Ui.Arrow rArrow;
    private LinearLayout rHomeBox;
    private View lockView;
    private ScrollView pageScroll;

    // Tab Lari
    private TextView gpsText, startBtn, mapChip, goalBig, goalUnit, goalSub;
    private LocationListener warm;
    private TextView readyGps;
    private float warmAcc = -1;
    private long warmAt;
    private int target;

    // Layar lari
    View recView;
    private TextView rDist, rStatus, rTime, rPace, rAvg, rTarget;
    private Ui.Bar rBar;

    private View detail;
    private FrameLayout sheet;
    private Runnable sheetBack;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        pref = Ui.pref(this);
        MapView.vivid = pref.getBoolean("petaWarna", true);
        if (!pref.contains("v14")) { SharedPreferences.Editor e = pref.edit().putBoolean("v14", true); if (pref.getBoolean("planOn", false)) e.putInt("target", PLAN); e.apply(); }
        target = pref.getInt("target", 0);
        if (b != null) { tab = b.getInt("tab"); onbStep = b.getInt("onb"); onbPick = b.getInt("onbPick", -1); }
        if (b == null && RunService.live == null) Db.get(this).purge();
        Reminder.schedule(this); Update.schedule(this); Drive.schedule(this);
        netPool.execute(() -> { Db.get(this).fillSigs(); DownloadService.remember(this); });
        yt = new YtUi(this); netPool.execute(() -> { YtCache.trim(this); Art.trim(this); });
        root = new FrameLayout(this);
        page = new FrameLayout(this);
        toastBox = new FrameLayout(this);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            // Papan ketik: naikkan isi supaya kolom catatan terlihat.
            root.setPadding(0, 0, 0, in.getInsets(WindowInsets.Type.ime()).bottom);
            if (tabs == null || i.top != topIn || i.bottom != botIn) { topIn = i.top; botIn = i.bottom; build(); }
            return WindowInsets.CONSUMED;
        });
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); b.putInt("onb", onbStep); b.putInt("onbPick", onbPick); }

    private void build() {
        root.removeAllViews(); yt.reset();
        recView = null; detail = null; sheet = null; readyGps = null; lockView = null; countView = null; pane = null; bigMap = null; leave = null; builderMap = null; homeMap = null; onbView = null; tour = null;
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(12), 0, Ui.dp(12), botIn);
        root.addView(tabs, new FrameLayout.LayoutParams(-1, Ui.dp(58) + botIn, Gravity.BOTTOM));
        root.addView(toastBox, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        toastBox.setPadding(Ui.dp(16), 0, Ui.dp(16), Ui.dp(70) + botIn);
        go(tab);
        if (!pref.getBoolean("onb", false) && RunService.live == null) onboard(onbStep, 0);
        else if (pref.contains("tour")) { if (RunService.live == null) tourStart(pref.getInt("tour", 0)); else pref.edit().remove("tour").apply(); }
        if (shown) syncRun();
        shortcut();
        musicAsked |= MUSIC.equals(getIntent().getAction()); prepAsked |= PREP.equals(getIntent().getAction()); updAsked |= Update.OPEN.equals(getIntent().getAction()); setIntent(new Intent());
        if (shown) asked(); // saat aplikasi baru dibuka, layar selesai dibuat setelah onResume
    }

    /** Jalankan yang diminta lewat pintasan atau notifikasi. */
    private void asked() {
        if (prepAsked) { prepAsked = false; prep(); }
        if (musicAsked) { musicAsked = false; if (onbView == null && tour == null && !yt.show() && recView == null) go(2); }
        if (updAsked) { updAsked = false; if (recView == null && onbView == null) updateSheet(); }
        else lookUpdate();
        if (pref.getBoolean("onb", false) && onbView == null && tour == null && recView == null && detail == null && RunService.live == null && !NEWS.equals(pref.getString("seen", ""))) {
            pref.edit().putString("seen", NEWS).apply(); toast("Ada fitur baru di Miletape", "Lihat", () -> openPane(ALL));
        }
    }

    /** Versi terakhir yang membawa fitur baru untuk diumumkan sekali. */
    private static final String NEWS = "1.9.8", ALL = "Semua fitur";

    /** Kartu pemberitahuan di dalam halaman. @param shut dijalankan saat ditutup, null kalau tidak bisa ditutup */
    LinearLayout notice(String t, String s, String act, Runnable run, Runnable shut) {
        LinearLayout l = Ui.col(this); l.setBackground(Ui.round(Ui.a(Ui.fg, 22), 18)); l.setPadding(Ui.dp(18), Ui.dp(shut == null ? 16 : 6), Ui.dp(6), Ui.dp(act == null ? 14 : 16));
        LinearLayout r = Ui.row(this); r.addView(Ui.tv(this, t, 17, Ui.semi, Ui.fg), Ui.w(1)); l.addView(r);
        if (shut != null) r.addView(tool(R.drawable.ic_close, "Tutup pemberitahuan", Ui.dim(), () -> { l.setVisibility(View.GONE); shut.run(); }), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        l.addView(Ui.tv(this, s, 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, shut == null ? 4 : 0, 12, 0));
        if (act != null) {
            boolean main = act.startsWith("Masuk"); TextView b = Ui.button(this, act, main ? Ui.AC : Ui.a(Ui.fg, 30), main ? Ui.INK : Ui.fg, 48); b.setTextSize(16); b.setPadding(Ui.dp(20), 0, Ui.dp(20), 0); b.setOnClickListener(v -> run.run());
            l.addView(b, Ui.lp(-2, Ui.dp(48), 0, 12, 0, 0));
        }
        return l;
    }

    /** Petunjuk satu fitur, muncul sampai ditutup atau dipakai. @return null kalau sudah pernah */
    LinearLayout tip(String key, String t, String s, String act, Runnable run) {
        if (pref.getBoolean("tip_" + key, false)) return null;
        Runnable did = () -> tipDone(key);
        return notice(t, s, act, () -> { did.run(); run.run(); }, did);
    }
    void tipDone(String key) { pref.edit().putBoolean("tip_" + key, true).apply(); }

    /** Pengingat akun: belum masuk, atau cadangannya terhenti. Kalau ditutup di Riwayat, muncul lagi setelah 14 hari. */
    private LinearLayout guardData(int runs, boolean can) {
        String bad = pref.getString("driveErr", null);
        if (Drive.account(this) != null) return bad == null || Drive.busy ? null : notice("Cadangan ke Drive terhenti", bad, "Coba lagi", this::driveSync, null);
        if (can && System.currentTimeMillis() < pref.getLong("safeNo", 0)) return null;
        return notice(runs > 0 ? "Riwayatmu hanya ada di HP ini" : "Amankan riwayat larimu", (runs > 0 ? runs + " lari" : "Riwayat") + " akan ikut hilang kalau aplikasi dihapus atau HP rusak. Masuk dengan Google supaya dicadangkan otomatis.",
                "Masuk dengan Google", () -> pick(Drive.choose(), 14), can ? () -> pref.edit().putLong("safeNo", System.currentTimeMillis() + 14 * 86400000L).apply() : null);
    }

    void pinMusic() {
        android.appwidget.AppWidgetManager w = android.appwidget.AppWidgetManager.getInstance(this);
        if (!w.isRequestPinAppWidgetSupported() || !w.requestPinAppWidget(MusicWidget.name(this), null, null)) toast("Tekan lama layar utama, pilih Widget, lalu Miletape", null, null);
    }

    /** Daftar semua fitur. Tiap baris membuka tempat aslinya. */
    private void features(LinearLayout l) {
        List<Db.Run> runs = Db.get(this).runs();
        Runnable last = () -> { if (runs.isEmpty()) toast("Muncul di Riwayat setelah lari pertamamu", null, null); else { leavePane(() -> { go(1); openDetail(runs.get(0).id); }); } };
        Object[][] f = {
                {"Lari"},
                {"Target dan lawan", "Kejar jarak, jaga pace, atau lawan rekormu sendiri", (Runnable) () -> leavePane(() -> { go(0); goalSheet(); })},
                {"Rute", "Gambar rute sendiri di peta, lalu ikuti", (Runnable) () -> leavePane(() -> { go(0); routeSheet(); })},
                {"Latihan 5 km", "Program " + Plan.WEEKS + " minggu untuk yang baru mulai", (Runnable) () -> leavePane(() -> openPane("Latihan 5 km"))},
                {"Island", "Jarak tetap terlihat di bawah notch saat membuka aplikasi lain", (Runnable) () -> leavePane(() -> openPane("Island dan widget"))},
                {"Tombol SOS", "Kirim posisimu lewat SMS saat darurat", (Runnable) () -> leavePane(() -> openPane("Kontak darurat"))},
                {"Musik"},
                {"Lirik berjalan", "Buka pemutar, ketuk Lirik. Ketuk satu baris untuk lompat ke situ", (Runnable) () -> leavePane(() -> { go(2); if (MusicService.live != null || MusicService.saved(this) != null) yt.show(); else toast("Putar satu lagu dulu, lalu buka pemutarnya", null, null); })},
                {"Widget musik", "Sampul, tombol putar, dan lirik di layar utama HP", (Runnable) this::pinMusic},
                {"Lagu ikut ritme lari", "Tempo lagu berikutnya mendekati langkahmu", (Runnable) () -> leavePane(() -> openPane("Musik"))},
                {"Setelah lari"},
                {"Putar ulang rute", "Rutemu digambar lagi di peta miring, seperti video pendek", last},
                {"Kartu untuk dibagikan", "Pilih desain, atur letaknya, tambahkan foto dan daftar lagu", last},
                {"Misi mingguan", "Tantangan kecil yang berganti tiap Senin", (Runnable) () -> leavePane(() -> go(4))},
                {"Data"},
                {"Cadangan otomatis", Drive.account(this) == null ? "Belum masuk. Riwayat hanya ada di HP ini" : driveLine(), (Runnable) () -> leavePane(() -> openPane("Akun dan cadangan"))}};
        LinearLayout g = null;
        for (Object[] x : f) {
            if (x.length == 1) { l.addView(sub((String) x[0], null)); g = Ui.col(this); l.addView(g, Ui.lp(-1, -2, 0, 4, 0, 0)); }
            else link(g, (String) x[0], (String) x[1], (Runnable) x[2]);
        }
    }
    private void leavePane(Runnable then) { closeDetail(); then.run(); }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Update.OPEN.equals(i.getAction())) updAsked = true;
        if (MUSIC.equals(i.getAction())) musicAsked = true;
        if (PREP.equals(i.getAction())) prepAsked = true; // dijalankan di onResume, saat aplikasi sudah di depan
    }

    // ---------- Siapkan GPS ----------
    static final String PREP = "id.jejak.lari.PREP";
    static final String MUSIC = "id.jejak.lari.MUSIK";   // dari widget musik
    private boolean musicAsked;
    private boolean prepAsked;
    private long coldAt;                     // kapan pemanasan GPS terakhir dimulai karena data orbit basi

    /** Tekan lama ikon aplikasi: Siapkan GPS, lalu HP boleh masuk kantong. */
    private void shortcut() {
        android.content.pm.ShortcutManager sm = getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) return;
        try {
            sm.setDynamicShortcuts(List.of(new android.content.pm.ShortcutInfo.Builder(this, "prep").setShortLabel("Siapkan GPS").setLongLabel("Siapkan GPS, layar boleh mati")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_here)).setIntent(new Intent(this, MainActivity.class).setAction(PREP)).build()));
        } catch (RuntimeException e) { android.util.Log.w("jejak", "pintasan: " + e); }
    }

    /** GPS dipanaskan di tab Lari, saat pencarian belum selesai, atau di tab mana saja kalau data orbit basi (paling sering tiap 15 menit). */
    private boolean wantWarm(int t) {
        if (t == 0 || hunting()) return true;
        if (Prep.live != null || RunService.live != null || System.currentTimeMillis() - coldAt < 15 * 60000L || !gpsCold()) return false;
        coldAt = System.currentTimeMillis();
        return true;
    }

    private void prep() {
        if (!fine() || !gpsOn()) { whereSheet(); return; }
        if (RunService.live != null || Prep.live != null) return;
        assist();
        try { Prep.begin(this); toast("GPS sedang disiapkan. Layar boleh dimatikan, nanti HP bergetar kalau sudah siap.", null, null); }
        catch (RuntimeException e) { android.util.Log.w("jejak", "siapkan gps: " + e); }
    }

    private void gpsSheet() {
        if (!fine() || !gpsOn()) { whereSheet(); return; }
        boolean ok = warmAcc > 0 && RunService.now() - warmAt < 5000;
        LinearLayout l = openSheet(ok ? "GPS siap" : "Mencari GPS");
        l.addView(Ui.tv(this, ok ? "Akurasi " + Math.round(warmAcc) + " m. Tekan Mulai kapan saja." : satWord() + "." + satTip(), 17, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 8));
        if (Prep.live != null) wide(l, "Berhenti menyiapkan GPS", false, () -> { startService(new Intent(this, Prep.class).setAction("stop")); closeSheet(); });
        else if (!ok) {
            l.addView(Ui.tv(this, "Siapkan GPS sambil jalan ke tempat lari. Pencarian tetap jalan walau layar mati, lalu berhenti sendiri begitu siap atau setelah 10 menit. Bisa juga lewat tekan lama ikon Miletape.", 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 8));
            wide(l, "Siapkan GPS", true, () -> { closeSheet(); prep(); });
        }
    }

    void go(int t) {
        int keep = t == tab && pageScroll != null ? pageScroll.getScrollY() : 0;
        pageScroll = null;
        tab = t;
        String[] n = {"Lari", "Misi", "Riwayat", "Musik", "Setelan"};
        int[] ic = {R.drawable.ic_run, R.drawable.ic_goal, R.drawable.ic_list, R.drawable.ic_music, R.drawable.ic_set}, id = {0, 4, 1, 2, 3}; // nomor tab lama tetap
        tabs.removeAllViews();
        for (int i = 0; i < n.length; i++) {
            int k = id[i], col = k == t ? Ui.fg : Ui.a(Ui.fg, 140);
            LinearLayout c = Ui.col(this);
            c.setGravity(Gravity.CENTER);
            c.addView(Ui.icon(this, ic[i], k == t ? Ui.ac() : col), new LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(26)));
            c.addView(Ui.tv(this, n[i], 12, k == t ? Ui.semi : Ui.med, col), Ui.lp(-2, -2, 0, 2, 0, 0));
            c.setOnClickListener(v -> { if (tab != k) go(k); });
            c.setSelected(k == t); c.setContentDescription(n[i]); Ui.role(c, "android.widget.Button");
            tabs.addView(c, new LinearLayout.LayoutParams(0, -1, 1));
        }
        page.removeAllViews();
        gpsText = null; startBtn = null; mapChip = null; goalBig = null; songList = null;
        page.addView(t == 0 ? home() : t == 1 ? history() : t == 2 ? music() : t == 4 ? missions() : settings(), new FrameLayout.LayoutParams(-1, -1));
        if (pageScroll != null && keep > 0) { ScrollView ps = pageScroll; ps.post(() -> ps.scrollTo(0, keep)); }
        warm(shown && wantWarm(t));
        if (pane != null) fillPane();
    }

    // ---------- Perkenalan ----------
    // Acuan: Runna https://mobbin.com/flows/1689d6d5-e245-4369-9dae-320bd863136b (satu pertanyaan per layar, batang kemajuan)
    // dan https://mobbin.com/screens/4f37f044-5a8a-45d2-b2ab-6396fb219c79 (izin dalam satu daftar),
    // Oura https://mobbin.com/screens/1d5c2615-d6f8-4969-8d16-71bf186a8b44 (garis rute sebagai gambar)

    private static final int ONB = 5;
    private FrameLayout onbView;
    private int onbStep, onbPick = -1;
    private String onbSaid;
    private Runnable onbPaint;
    private boolean onbAsked;

    private void onboard(int step, int dir) {
        onbStep = step; onbPaint = null;
        if (onbView == null) {
            onbView = new FrameLayout(this); onbView.setClickable(true); onbView.setBackgroundColor(Ui.bg);
            root.addView(onbView, new FrameLayout.LayoutParams(-1, -1));
            hideBack(true);
        }
        onbView.removeAllViews();
        LinearLayout l = Ui.col(this); l.setPadding(Ui.dp(24), topIn + Ui.dp(8), Ui.dp(24), botIn + Ui.dp(16));
        onbView.addView(l, new FrameLayout.LayoutParams(-1, -1));
        if (step > 0) {
            LinearLayout top = Ui.row(this);
            top.addView(tool(R.drawable.ic_back, "Kembali", Ui.fg, () -> onboard(onbStep - 1, -1)), Ui.lp(Ui.dp(48), Ui.dp(48), -14, 0, 0, 0));
            Ui.Bar b = new Ui.Bar(this); b.set(step / (ONB - 1.0)); b.setContentDescription("Langkah " + step + " dari " + (ONB - 1));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, Ui.dp(6), 1); bp.setMargins(Ui.dp(8), 0, Ui.dp(42), 0); top.addView(b, bp);
            l.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(52)));
        }
        LinearLayout c = Ui.col(this);
        l.setClipToPadding(false); c.setClipChildren(false); l.setClipChildren(false);
        if (step == 0 || step == 4) l.addView(c, new LinearLayout.LayoutParams(-1, 0, 1));
        else { ScrollView s = new ScrollView(this); s.setVerticalScrollBarEnabled(false); s.addView(c); l.addView(s, new LinearLayout.LayoutParams(-1, 0, 1)); }
        LinearLayout foot = Ui.col(this); l.addView(foot);
        if (step == 0) {
            RouteArt art = new RouteArt(this); LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, 0, 1); ap.setMargins(-Ui.dp(24), 0, -Ui.dp(24), Ui.dp(20)); c.addView(art, ap);
            // Alasan masuk dan pilihan melewatinya: Vocabulary https://mobbin.com/screens/62f02032-d47e-49ff-9bef-1424e97d00ac
            // dan Google Photos https://mobbin.com/screens/7350a3ee-deb9-4c6b-adad-8c6d8f2ab516
            TextView say = onbHead(c, "Catat tiap larimu", ""); say.setMinLines(4); boolean[] was = {false};
            onbPaint = () -> {
                foot.removeAllViews(); String acc = Drive.account(this), bad = pref.getString("driveErr", null); boolean in = acc != null && pref.getLong("driveAt", 0) > 0;
                if (was[0] && !Drive.busy && in && bad == null) { onboard(1, 1); return; }
                was[0] = Drive.busy;
                say.setText(Drive.busy ? "Memeriksa cadangan lama di Google Drive-mu." : in ? "Sudah masuk sebagai " + acc + ". Riwayatmu dicadangkan otomatis tiap selesai lari."
                        : bad != null || onbSaid != null ? (bad != null ? bad : onbSaid) + " Kamu bisa mencoba lagi, atau lewati dulu."
                        : "Masuk dengan Google supaya riwayat lari, lagu favorit, dan selera musikmu tidak hilang saat aplikasi dihapus atau ganti HP. Disimpan di Google Drive milikmu sendiri.");
                TextView go = wide(foot, Drive.busy ? "Sebentar" : in ? "Lanjut" : "Masuk dengan Google", true, () -> { if (Drive.busy) return; if (in) onboard(1, 1); else { onbSaid = null; pick(Drive.choose(), 14); } });
                if (Drive.busy) { go.setEnabled(false); go.setAlpha(0.5f); Runnable me = onbPaint; h.postDelayed(() -> { if (onbPaint == me && onbStep == 0 && !isDestroyed()) me.run(); }, 500); }
                TextView skip = wide(foot, "Lewati", false, () -> onboard(1, 1)); if (in) skip.setVisibility(View.INVISIBLE);
            };
            onbPaint.run();
        } else if (step == 1) {
            onbHead(c, "Kamu lari untuk apa?", "Bisa diganti kapan saja lewat tombol Target.");
            int[] id = {PLAN, 0, 2};
            String[][] n = {{"Baru mulai lari", "Rencana " + Plan.WEEKS + " minggu, lari diselingi jalan, sampai kuat 30 menit tanpa henti"},
                    {"Lari santai", "Tanpa target, cukup dicatat"}, {"Mengejar jarak", "Target 5 km tiap lari"}};
            if (onbPick < 0) onbPick = target;
            LinearLayout[] v = new LinearLayout[3];
            Runnable paint = () -> { for (int i = 0; i < 3; i++) {
                boolean on = id[i] == onbPick; v[i].setBackground(Ui.round(on ? Ui.AC : Ui.a(Ui.fg, 22), 18)); v[i].setSelected(on);
                ((TextView) v[i].getChildAt(0)).setTextColor(on ? Ui.INK : Ui.fg); ((TextView) v[i].getChildAt(1)).setTextColor(on ? Ui.a(Ui.INK, 215) : Ui.dim());
            } };
            for (int i = 0; i < 3; i++) {
                int k = id[i];
                v[i] = Ui.col(this); v[i].setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(16)); Ui.role(v[i], "android.widget.RadioButton");
                v[i].addView(Ui.tv(this, n[i][0], 19, Ui.semi, Ui.fg)); v[i].addView(Ui.tv(this, n[i][1], 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 4, 0, 0));
                v[i].setOnClickListener(x -> { onbPick = k; paint.run(); });
                c.addView(v[i], Ui.lp(-1, -2, 0, 10, 0, 0));
            }
            paint.run();
            wide(foot, "Lanjut", true, () -> { if (onbPick != target) { if (target == PLAN) pref.edit().putBoolean("planOn", false).apply(); setTarget(onbPick); } onboard(2, 1); });
        } else if (step == 2) {
            onbHead(c, "Sedikit tentang kamu", "Berat badan dipakai untuk memperkirakan kalori. Bisa diganti di Setelan.");
            stepper(c, "Per minggu", "goal", 15, 5, 100, 5, x -> x + " km", null);
            stepper(c, "Berat badan", "kg", 60, 35, 150, 1, x -> x + " kg", null);
            toggle(c, "Suara tiap 1 km", "Menyebut jarak, waktu, dan pace", "voice", null);
            wide(foot, "Lanjut", true, () -> onboard(3, 1));
        } else if (step == 3) {
            onbHead(c, "Izin yang dibutuhkan", "Lokasi wajib supaya larimu bisa dicatat. Sisanya boleh menyusul.");
            LinearLayout g = Ui.col(this); c.addView(g);
            onbPaint = () -> {
                g.removeAllViews(); foot.removeAllViews();
                onbPerm(g, "Lokasi", "Menghitung jarak dan menggambar rute", Manifest.permission.ACCESS_FINE_LOCATION);
                onbPerm(g, "Notifikasi", "Jarak dan tombol jeda di layar kunci", Manifest.permission.POST_NOTIFICATIONS);
                onbPerm(g, "Aktivitas fisik", "Menghitung langkah per menit", Manifest.permission.ACTIVITY_RECOGNITION);
                onbPerm(g, "Musik", "Memutar lagu yang ada di HP", Manifest.permission.READ_MEDIA_AUDIO);
                boolean over = Settings.canDrawOverlays(this);
                LinearLayout r = row(g, "Island", Ui.tv(this, "Jarak di bawah notch saat kamu membuka aplikasi lain", 15, Ui.reg, Ui.dim()));
                r.addView(Ui.tv(this, over ? "Aktif" : "Aktifkan", 16, over ? Ui.reg : Ui.semi, over ? Ui.dim() : Ui.fg));
                if (!over) { Ui.role(r, "android.widget.Button"); r.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))); }
                List<String> need = onbNeed();
                if (!fine() && onbAsked && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) wide(foot, "Buka setelan aplikasi", true, this::appSettings);
                else if (!need.isEmpty() && !(fine() && onbAsked)) wide(foot, "Izinkan", true, this::onbAsk);
                else wide(foot, "Lanjut", true, () -> onboard(4, 1));
                if (!fine()) wide(foot, "Nanti saja", false, this::onbDone);
            };
            onbPaint.run();
        } else {
            TextView note = onbHead(c, "Peta sekitarmu", "");
            MapView m = new MapView(this); m.still = true; m.setContentDescription("Peta sekitarmu"); clip(m, 22);
            c.addView(m, 1, new LinearLayout.LayoutParams(-1, 0, 1)); // peta di antara judul dan penjelasan
            wide(foot, "Masuk ke Miletape", true, this::onbDone);
            TextView pick = wide(foot, "Pilih kotaku", false, () -> citySheet(null));
            onbPaint = () -> {
                MapStore s = MapStore.get(this); boolean at = !Double.isNaN(lastLat); double[] was = seen();
                if (at) m.dot(lastLat, lastLon, lastAcc);
                List<Long> need = at ? s.around(lastLat, lastLon) : null;
                note.setOnClickListener(null); note.setClickable(false);
                if (!at && was != null && !m.placed()) { m.rough(-7.2, 110.4, 6.2); m.fly(was[0], was[1], MapView.CITY); }
                pick.setVisibility(at || was != null ? View.GONE : View.VISIBLE);
                note.setText(!gpsOn() ? "Lokasi di HP masih mati. Nyalakan dulu di panel cepat HP."
                        : !at && was != null ? "Mencari posisimu. Sementara petanya dibuka di kota pilihanmu."
                        : !at ? "Mencari posisimu. Di dalam ruangan bisa lama, jadi pilih kotamu dulu atau langsung lanjut."
                        : s.left > 0 ? "Mengunduh peta jalan di sekitarmu, sisa " + s.left + " bagian."
                        : need.isEmpty() ? "Peta jalan di sekitarmu sudah tersimpan. Bisa dipakai tanpa internet."
                        : s.link() == 0 ? "Peta jalan butuh internet sekali saja. Nanti diunduh sendiri saat ada Wi-Fi."
                        : s.auto() ? "Menyiapkan peta jalan di sekitarmu." : "Kamu memakai data seluler. Ketuk di sini untuk mengunduh peta jalan, " + mb(need) + ".");
                if (at && s.left == 0 && !need.isEmpty() && s.link() == 1 && !s.auto()) note.setOnClickListener(v -> s.fetch(need));
            };
            warm(true); coarse(); onbPaint.run();
        }
        if (dir != 0 && ValueAnimator.areAnimatorsEnabled()) { c.setAlpha(0); c.setTranslationX(Ui.dp(36) * dir); c.animate().alpha(1).translationX(0).setDuration(240).setInterpolator(Ui.OUT); }
    }

    /** Pembaca layar tidak boleh membaca layar di balik perkenalan. */
    private void hideBack(boolean on) { for (View v : new View[]{page, tabs}) v.setImportantForAccessibility(on ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO); }

    private TextView onbHead(LinearLayout c, String t, String s) {
        TextView a = Ui.tv(this, t, 32, Ui.semi, Ui.fg); a.setAccessibilityHeading(true); c.addView(a, Ui.lp(-1, -2, 0, 12, 0, 12));
        TextView b = Ui.tv(this, s, 17, Ui.reg, Ui.dim()); b.setMinHeight(Ui.dp(48)); c.addView(b, Ui.lp(-1, -2, 0, onbStep == 4 ? 16 : 0, 0, 12));
        return b;
    }

    private void onbPerm(LinearLayout g, String t, String s, String p) {
        boolean ok = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
        LinearLayout r = row(g, t, Ui.tv(this, s, 15, Ui.reg, Ui.dim()));
        r.addView(Ui.tv(this, ok ? "Diizinkan" : onbAsked ? "Ditolak" : "Belum", 16, ok ? Ui.reg : Ui.med, ok ? Ui.dim() : Ui.fg));
    }

    private List<String> onbNeed() {
        List<String> l = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.READ_MEDIA_AUDIO})
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) l.add(p);
        return l;
    }

    private void onbAsk() { pref.edit().putBoolean("askedSteps", true).putBoolean("askedAudio", true).apply(); requestPermissions(onbNeed().toArray(new String[0]), 5); }

    private void appSettings() { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }

    private void onbDone() {
        pref.edit().putBoolean("onb", true).putString("seen", NEWS).apply();
        View v = onbView; onbView = null; onbPaint = null; onbStep = 0; onbPick = -1;
        if (homeMap != null) homeMap.follow = true;
        hideBack(false); go(0); syncRun(); coarse();
        tourStart(0); v.bringToFront();
        if (ValueAnimator.areAnimatorsEnabled()) v.animate().alpha(0).setDuration(200).withEndAction(() -> root.removeView(v)); else root.removeView(v);
    }

    private Tour tour;
    private void tourStart(int step) {
        if (RunService.live != null || tour != null) return;
        if (tab != 0) go(0);
        hideBack(true); tour = new Tour(this); root.addView(tour, new FrameLayout.LayoutParams(-1, -1)); tour.show(step);
    }
    void tourEnd() {
        pref.edit().remove("tour").apply(); if (tour == null) return;
        Tour v = tour; tour = null; hideBack(false);
        if (ValueAnimator.areAnimatorsEnabled()) v.animate().alpha(0).setDuration(120).withEndAction(() -> root.removeView(v)); else root.removeView(v);
    }
    View tourTarget(String name) {
        if (name.equals("Mulai")) return startBtn;
        ArrayList<View> l = new ArrayList<>(); (name.equals("Target") ? homePanel : tabs).findViewsWithText(l, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        return l.isEmpty() ? null : l.get(0);
    }

    private boolean nowPos, asking;
    private long askedAt;
    /** Posisi kasar dari Wi-Fi atau menara seluler supaya peta langsung ke tempatmu. Tidak dipakai untuk menghitung jarak. */
    private void coarse() {
        if (!fine() || asking || nowPos || warmAcc > 0 || askedAt > 0 && RunService.now() - askedAt < 15000) return;
        askedAt = RunService.now();
        LocationManager lm = getSystemService(LocationManager.class);
        for (String p : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            if (!lm.hasProvider(p) || !lm.isProviderEnabled(p)) continue;
            asking = true;
            lm.getCurrentLocation(p, null, getMainExecutor(), x -> {
                asking = false;
                if (x == null || warmAcc > 0 || RunService.live != null && !RunService.live.eng.pts.isEmpty()) return;
                nowPos = true; lastLat = x.getLatitude(); lastLon = x.getLongitude(); lastAcc = x.hasAccuracy() ? x.getAccuracy() : 500;
                if (homeMap != null) homeMap.dot(lastLat, lastLon, lastAcc);
                if (recView != null) rMap.dot(lastLat, lastLon, lastAcc);
                gpsLine();
            });
            return;
        }
    }

    // ---------- Tab Lari ----------
    // Acuan susunan: Nike Run Club https://mobbin.com/screens/13ac4d1d-b7c8-449b-8a5e-5be954efb76d
    // dan Strava https://mobbin.com/screens/616b1ae8-492e-4133-b49f-af7f942873b4

    private View home() {
        FrameLayout f = new FrameLayout(this);
        if (homeMap == null) { homeMap = new MapView(this); homeMap.setContentDescription("Peta sekitarmu"); }
        if (homeMap.getParent() != null) ((ViewGroup) homeMap.getParent()).removeView(homeMap);
        f.addView(homeMap, new FrameLayout.LayoutParams(-1, -1));
        Db.Way w = Db.get(this).way(pref.getLong("way", 0));
        boolean fresh = w != null && homeMap.route == null;
        homeMap.route = w == null ? null : w.ll;
        homeMap.padTop = topIn;
        lastPos();
        if (fresh) homeMap.fit(w.ll);

        f.addView(lid(), new FrameLayout.LayoutParams(-1, topIn));
        LinearLayout top = Ui.col(this);
        gpsText = pill(""); gpsText.setEllipsize(android.text.TextUtils.TruncateAt.END); top.addView(gpsText, new LinearLayout.LayoutParams(-2, Ui.dp(40)));
        gpsText.setOnClickListener(v -> { if (RunService.live != null) openRec(true); else gpsSheet(); }); Ui.role(gpsText, "android.widget.Button");
        mapChip = pill(""); mapChip.setVisibility(View.GONE); top.addView(mapChip, Ui.lp(-2, Ui.dp(44), 0, 8, 0, 0));
        LinearLayout bar = Ui.row(this); bar.setGravity(Gravity.TOP); bar.addView(top, Ui.w(1)); bar.addView(accountBtn(), Ui.lp(-2, Ui.dp(40), 8, 0, 0, 0));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2); tp.setMargins(Ui.dp(16), topIn + Ui.dp(10), Ui.dp(16), 0);
        f.addView(bar, tp);

        LinearLayout p = Ui.col(this);
        p.setBackground(top(Ui.bg)); p.setClickable(true); p.setPadding(Ui.dp(24), Ui.dp(20), Ui.dp(24), Ui.dp(58 + 14) + botIn);
        LinearLayout g = Ui.col(this);
        LinearLayout big = Ui.row(this); big.setGravity(Gravity.BOTTOM);
        goalBig = Ui.tv(this, "", 60, Ui.semi, Ui.fg); goalBig.setLineSpacing(0, 1); goalUnit = Ui.tv(this, "", 22, Ui.med, Ui.dim());
        big.addView(goalBig); big.addView(goalUnit, Ui.lp(-2, -2, 8, 0, 0, 10));
        goalSub = Ui.tv(this, "", 16, Ui.reg, Ui.dim());
        g.addView(big); g.addView(goalSub, Ui.lp(-1, -2, 0, 2, 0, 0));
        g.setOnClickListener(v -> goalSheet()); Ui.role(g, "android.widget.Button");
        p.addView(g);

        LinearLayout c = Ui.row(this);
        c.addView(side(R.drawable.ic_set, "Target", this::goalSheet), Ui.w(1));
        startBtn = Ui.button(this, "Mulai", Ui.AC, Ui.INK, 96); startBtn.setTextSize(21);
        startBtn.setOnClickListener(v -> { if (RunService.live != null) openRec(true); else tryStart(); });
        c.addView(startBtn, new LinearLayout.LayoutParams(Ui.dp(96), Ui.dp(96)));
        c.addView(side(R.drawable.ic_route, "Rute", this::routeSheet), Ui.w(1));
        p.addView(c, Ui.lp(-1, -2, 0, 16, 0, 0));
        homePanel = p;
        f.addView(dock(homeMap, p, null), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        paintGoal();
        gpsLine();
        return f;
    }

    /** Kanan atas peta: tombol masuk, atau huruf depan akun kalau sudah masuk. */
    private View accountBtn() {
        String acc = Drive.account(this); boolean bad = acc != null && !Drive.busy && pref.getString("driveErr", null) != null;
        TextView t = pill(acc == null ? "Masuk" : bad ? "Cek akun" : acc.substring(0, 1).toUpperCase(Locale.ROOT)); Ui.role(t, "android.widget.Button"); Ui.press(t);
        if (acc == null || bad) { t.setTextColor(Ui.bg); t.setBackground(Ui.round(Ui.fg, 22)); } else { t.setTypeface(Ui.semi); t.setPadding(0, 0, 0, 0); t.setMinWidth(Ui.dp(40)); }
        t.setContentDescription(acc == null ? "Masuk dengan Google" : bad ? "Cadangan terhenti, cek akun" : "Akun Google");
        t.setOnClickListener(v -> { if (acc == null) pick(Drive.choose(), 14); else openPane("Akun dan cadangan"); });
        return t;
    }

    /** Panel bawah dengan sumber peta dan tombol posisi di atasnya. Peta diberi tahu tingginya supaya titik tetap di tengah bagian yang terlihat. */
    private LinearLayout dock(MapView m, View panel, View left) {
        LinearLayout d = Ui.col(this);
        FrameLayout over = new FrameLayout(this);
        LinearLayout lo = Ui.col(this);
        if (left != null) lo.addView(left, Ui.lp(-2, Ui.dp(40), 0, 0, 0, 6));
        TextView cr = Ui.tv(this, MapStore.CREDIT, 11, Ui.reg, Ui.a(Ui.fg, 200)); cr.setShadowLayer(3, 0, 0, Ui.bg); cr.setMaxLines(1); lo.addView(cr, Ui.lp(-2, -2, 0, 0, 0, 0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START); lp.setMargins(Ui.dp(16), 0, 0, Ui.dp(8)); over.addView(lo, lp);
        ImageView here = tool(R.drawable.ic_here, "Ke posisiku", Ui.fg, () -> { if (Double.isNaN(m.dotLat) && RunService.live == null) whereSheet(); else m.here(); });
        here.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52), Gravity.BOTTOM | Gravity.END); hp.setMargins(0, 0, Ui.dp(16), Ui.dp(12)); over.addView(here, hp);
        ImageView vol = tool(R.drawable.ic_volume, "Volume musik", Ui.fg, this::volume); vol.setBackground(Ui.round(Ui.over(), 26)); volBtns.add(vol); paintVol();
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52), Gravity.BOTTOM | Gravity.END); vp.setMargins(0, 0, Ui.dp(16), Ui.dp(74)); over.addView(vol, vp);
        d.addView(over, new LinearLayout.LayoutParams(-1, -2));
        d.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (m.padBottom != b - t) { m.padBottom = b - t; m.invalidate(); } });
        return d;
    }

    /** Alas jam dan ikon status di atas peta. */
    private View lid() { View v = new View(this); v.setBackgroundColor(Ui.a(Ui.bg, 205)); return v; }

    private TextView pill(String s) {
        TextView t = Ui.tv(this, s, 15, Ui.med, Ui.fg);
        t.setGravity(Gravity.CENTER); t.setBackground(Ui.round(Ui.over(), 22)); t.setPadding(Ui.dp(16), 0, Ui.dp(16), 0); t.setMaxLines(1);
        return t;
    }

    private View side(int icon, String t, Runnable run) {
        LinearLayout l = Ui.col(this); l.setGravity(Gravity.CENTER);
        ImageView i = Ui.icon(this, icon, Ui.fg); i.setBackground(Ui.round(Ui.a(Ui.fg, 26), 28));
        l.addView(i, new LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));
        l.addView(Ui.tv(this, t, 14, Ui.med, Ui.fg), Ui.lp(-2, -2, 0, 7, 0, 0));
        l.setContentDescription(t); Ui.role(l, "android.widget.Button"); Ui.press(l); l.setOnClickListener(v -> run.run());
        return l;
    }

    private void lastPos() {
        if (Double.isNaN(lastLat) && fine()) {
            LocationManager lm = getSystemService(LocationManager.class); Location b = null;
            for (String s : lm.getProviders(true)) { Location x = lm.getLastKnownLocation(s); if (x != null && (b == null || x.getTime() > b.getTime())) b = x; }
            if (b != null) { lastLat = b.getLatitude(); lastLon = b.getLongitude(); lastAcc = b.getAccuracy(); }
        }
        if (!Double.isNaN(lastLat)) { homeMap.dot(lastLat, lastLon, lastAcc); return; }
        List<Db.Run> r = Db.get(this).runs(); // belum ada posisi: buka peta di tempat lari terakhir
        if (homeMap.placed()) return;
        double[] s = seen();
        if (s != null) { homeMap.rough(s[0], s[1], MapView.CITY); return; }
        if (!r.isEmpty()) { List<RunEngine.Pt> q = Db.get(this).points(r.get(0).id); if (!q.isEmpty()) homeMap.rough(q.get(0).lat, q.get(0).lon, MapView.CITY); }
    }

    /** Tempat terakhir yang diketahui atau kota pilihan, null kalau belum ada. Hanya disimpan di HP. */
    private double[] seen() {
        String[] a = pref.getString("seen", "").split(",");
        try { return a.length == 2 ? new double[]{Double.parseDouble(a[0]), Double.parseDouble(a[1])} : null; } catch (NumberFormatException e) { return null; }
    }
    private void seen(double la, double lo) { pref.edit().putString("seen", String.format(Locale.US, "%.4f,%.4f", la, lo)).apply(); }

    /** Posisi belum ketemu: jelaskan sebabnya dan beri jalan keluar. */
    private void whereSheet() {
        LinearLayout l = openSheet("Posisimu belum ketemu");
        LocationManager lm = getSystemService(LocationManager.class);
        boolean net = lm.hasProvider(LocationManager.NETWORK_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        l.addView(Ui.tv(this, !fine() ? "Miletape belum boleh membaca lokasi." : !gpsOn() ? "Lokasi di HP masih mati."
                : (net ? "Akurasi Lokasi di HP ini mati, jadi posisi hanya bisa didapat dari satelit. " : "") + "Satelit butuh langit terbuka. Pertama kali bisa beberapa menit, setelah itu jauh lebih cepat.", 17, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 8));
        if (!fine()) wide(l, "Beri izin lokasi", true, () -> { closeSheet(); requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 6); });
        else if (!gpsOn()) wide(l, "Buka setelan Lokasi", true, () -> { closeSheet(); startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); });
        else if (net) wide(l, "Buka Akurasi Lokasi", true, () -> {
            closeSheet(); askedAt = 0;
            // Beberapa ROM tidak menampilkan layar ini di menu Setelan.
            try { startActivity(new Intent("com.google.android.gms.location.settings.LOCATION_ACCURACY").setPackage("com.google.android.gms")); }
            catch (android.content.ActivityNotFoundException | SecurityException e) { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); }
        });
        wide(l, "Pilih kota dulu", fine() && gpsOn() && !net, () -> citySheet(null));
    }

    private void citySheet(Runnable then) {
        LinearLayout l = openSheet("Kamu lari di mana?");
        EditText e = input("Cari kota atau kecamatan", "", 40); e.setSingleLine(true);
        l.addView(e, Ui.lp(-1, -2, 0, 0, 0, 6));
        LinearLayout g = Ui.col(this); g.setMinimumHeight(Ui.dp(310)); l.addView(g);
        List<MapStore.City> all = new ArrayList<>();
        Runnable paint = () -> {
            g.removeAllViews(); String q = e.getText().toString().trim().toLowerCase(Fmt.ID); int n = 0;
            for (int pass = 0; pass < 2; pass++) for (MapStore.City c : all) {
                String t = c.name.toLowerCase(Fmt.ID);
                if (n >= 5 || (pass == 0) != t.startsWith(q) || !t.contains(q)) continue;
                n++;
                link(g, c.name, null, () -> {
                    seen(c.lat, c.lon); closeSheet();
                    if (Double.isNaN(lastLat) && homeMap != null) { homeMap.follow = true; homeMap.rough(homeMap.lat(), homeMap.lon(), homeMap.zoom()); homeMap.fly(c.lat, c.lon, MapView.CITY); }
                    if (onbPaint != null) onbPaint.run();
                    gpsLine(); if (then != null) then.run();
                });
            }
            if (n == 0) g.addView(Ui.tv(this, all.isEmpty() ? "Membaca daftar kota" : "Tidak ada di peta. Coba nama kota terdekat.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 12, 0, 0));
        };
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable x) { paint.run(); }
        });
        paint.run();
        netPool.execute(() -> { List<MapStore.City> c = MapStore.get(this).cities(); h.post(() -> { all.addAll(c); paint.run(); }); });
    }

    private String mapTried = "";             // lingkungan yang sudah dicoba diunduh sendiri
    /** Tawaran atau kemajuan unduhan peta detail. */
    private void mapLine() {
        if (mapChip == null) return;
        MapStore m = MapStore.get(this);
        List<Long> need = Double.isNaN(lastLat) || m.left > 0 ? new ArrayList<>() : m.around(lastLat, lastLon);
        // Tunggu posisi GPS asli: posisi terakhir dari HP bisa saja di kota lain.
        String at = need.isEmpty() ? "" : (int) (MapTile.wx(lastLon) * 4096) + "," + (int) (MapTile.wy(lastLat) * 4096);
        if (!need.isEmpty() && (warmAcc > 0 || nowPos) && !mapTried.equals(at) && m.auto()) { mapTried = at; m.fetch(need); }
        int left = m.left, k = m.link();
        if (Double.isNaN(lastLat) && left == 0 && RunService.live == null) {
            boolean pick = seen() == null;
            mapChip.setVisibility(View.VISIBLE); mapChip.setText(pick ? "Pilih kotamu" : "Posisi belum ketemu, lihat caranya");
            mapChip.setTextColor(Ui.bg); mapChip.setBackground(Ui.round(Ui.fg, 22)); mapChip.setOnClickListener(v -> { if (pick) citySheet(null); else whereSheet(); });
            return;
        }
        mapChip.setVisibility(left > 0 || !need.isEmpty() ? View.VISIBLE : View.GONE);
        mapChip.setText(left > 0 ? "Mengunduh peta, sisa " + left : k == 0 ? "Peta detail perlu internet sekali" : "Unduh peta sekitar, " + mb(need));
        mapChip.setTextColor(left > 0 || k == 0 ? Ui.fg : Ui.bg); mapChip.setBackground(Ui.round(left > 0 || k == 0 ? Ui.over() : Ui.fg, 22));
        mapChip.setOnClickListener(left > 0 || k == 0 ? null : v -> { m.fetch(need); mapLine(); });
        mapChip.setClickable(left == 0 && k > 0);
    }

    private static String mb(List<Long> l) { double s = 0; for (long k : l) s += k >> 40 == MapStore.NEAR ? 0.25 : 0.12; return "\u00b1" + Math.max(1, Math.round(s)) + " MB"; }

    private double goalM() { return target == CUSTOM ? pref.getInt("tgKm", 7) * 1000.0 : target < INTERVAL ? TARGETS[target] : 0; }

    private void setTarget(int k) {
        target = k;
        SharedPreferences.Editor e = pref.edit().putInt("target", k);
        if (k == PLAN && !pref.getBoolean("planOn", false)) e.putBoolean("planOn", true);
        e.apply();
        if (k == PLAN) Reminder.schedule(this);
        paintGoal();
    }

    private void paintGoal() {
        if (goalBig == null) return;
        int done = pref.getInt("planDone", 0);
        String big, unit = "", sub = "";
        if (target == PLAN && done < Plan.TOTAL) { big = "Latihan " + (done % Plan.PER_WEEK + 1); unit = "minggu " + Plan.week(done); sub = Plan.text(Plan.session(done)); }
        else if (target == PLAN) { big = "Selesai"; sub = "Rencana 5 km tuntas. Pilih target lain."; }
        else if (target == INTERVAL) { Interval i = interval(); big = i.reps + " kali"; sub = "Lari " + Fmt.time(i.run * 1000L) + ", jalan " + Fmt.time(i.walk * 1000L) + ", total " + Fmt.spokenTime(i.total()); }
        else {
            big = goalM() == 0 ? "Bebas" : "" + Math.round(goalM() / 1000); unit = goalM() == 0 ? "" : "km";
            List<String> x = new ArrayList<>();
            if (pref.getBoolean("guard", false)) x.add("jaga pace " + Fmt.pace(pref.getInt("guardPace", 390)));
            if (pref.getLong("ghost", 0) != 0) x.add("lawan rekor");
            if (!x.isEmpty()) { sub = String.join(", ", x); sub = sub.substring(0, 1).toUpperCase(Fmt.ID) + sub.substring(1); }
            else { double s = 0; long mon = Widget.monday().getTimeInMillis(); for (Db.Run r : Db.get(this).runs()) if (r.started >= mon) s += r.dist; sub = Fmt.km1(s) + " dari " + pref.getInt("goal", 15) + " km minggu ini"; }
        }
        Db.Way w = Db.get(this).way(pref.getLong("way", 0));
        if (w != null) sub = (target == INTERVAL || target == PLAN ? sub + "\n" : "") + w.name + ", " + Fmt.km1(w.dist) + " km";
        goalBig.setText(big); goalBig.setTextSize(big.length() > 5 ? 44 : 60); goalUnit.setText(unit); goalSub.setText(sub);
    }

    private void goalSheet() {
        LinearLayout l = openSheet("Target lari");
        String[] n = {"Bebas", "3 km", "5 km", "10 km", "Jarak lain", "Interval", "Latihan"};
        int[] id = {0, 1, 2, 3, CUSTOM, INTERVAL, PLAN};
        TextView[] t = new TextView[n.length];
        LinearLayout box = Ui.col(this);
        LinearLayout r = null;
        Runnable[] paint = new Runnable[1];
        for (int i = 0; i < n.length; i++) {
            if (i == 0 || i == 4) { r = Ui.row(this); l.addView(r, Ui.lp(-1, -2, 0, i == 0 ? 0 : 8, 0, 0)); }
            int k = id[i];
            t[i] = Ui.tv(this, n[i], 16, Ui.med, Ui.fg); t[i].setGravity(Gravity.CENTER); Ui.role(t[i], "android.widget.RadioButton");
            t[i].setOnClickListener(v -> { setTarget(k); paint[0].run(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(48), 1); if (i != 0 && i != 4) p.leftMargin = Ui.dp(8);
            r.addView(t[i], p);
        }
        l.addView(box, Ui.lp(-1, -2, 0, 12, 0, 0));
        paint[0] = () -> {
            for (int i = 0; i < t.length; i++) { boolean on = id[i] == target; t[i].setBackground(Ui.round(on ? Ui.fg : Ui.a(Ui.fg, 24), 14)); t[i].setTextColor(on ? Ui.bg : Ui.fg); t[i].setTypeface(on ? Ui.semi : Ui.med); t[i].setSelected(on); }
            box.removeAllViews();
            if (target == INTERVAL) {
                java.util.function.IntFunction<String> f = x -> Fmt.time(x * 1000L);
                stepper(box, "Lari", "ivRun", 120, 30, 1800, 30, f, this::paintGoal);
                stepper(box, "Jalan", "ivWalk", 60, 30, 600, 30, f, this::paintGoal);
                stepper(box, "Ulangi", "ivRep", 8, 2, 30, 1, x -> x + " kali", this::paintGoal);
            } else if (target == PLAN) {
                int done = pref.getInt("planDone", 0);
                box.addView(Ui.tv(this, done >= Plan.TOTAL ? "Kamu sudah bisa lari 30 menit tanpa henti." : "Minggu " + Plan.week(done) + " dari " + Plan.WEEKS + ". " + Plan.text(Plan.session(done)) + ". Jalan 5 menit dulu untuk pemanasan.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 6, 0, 12));
                Ui.Bar b = new Ui.Bar(this); b.set(done / (double) Plan.TOTAL); box.addView(b, Ui.lp(-1, Ui.dp(8), 0, 0, 0, 8));
            } else {
                if (target == CUSTOM) stepper(box, "Jarak", "tgKm", 7, 1, 60, 1, x -> x + " km", this::paintGoal);
                link(box, "Penjaga pace", pref.getBoolean("guard", false) ? "Target " + Fmt.pace(pref.getInt("guardPace", 390)) + " /km" : "Mati", this::guardSheet);
                List<Db.Run> runs = Db.get(this).runs();
                link(box, "Lawan rekor sendiri", ghostText(runs), () -> ghostSheet(runs));
            }
        };
        paint[0].run();
        wide(l, "Selesai", true, this::closeSheet);
    }

    LinearLayout link(LinearLayout g, String t, String sub, Runnable run) {
        LinearLayout r = row(g, t, sub == null ? null : Ui.tv(this, sub, 15, Ui.reg, Ui.dim()));
        r.addView(Ui.icon(this, R.drawable.ic_fwd, Ui.dim())); Ui.role(r, "android.widget.Button");
        r.setOnClickListener(v -> run.run());
        return r;
    }

    TextView wide(LinearLayout l, String t, boolean main, Runnable run) {
        TextView b = Ui.button(this, t, main ? Ui.AC : Ui.a(Ui.fg, 30), main ? Ui.INK : Ui.fg, 54);
        b.setOnClickListener(v -> run.run());
        l.addView(b, Ui.lp(-1, Ui.dp(54), 0, 10, 0, 0));
        return b;
    }

    /** Pilihan sejajar, satu yang aktif. */
    LinearLayout seg(String[] n, int on, java.util.function.IntConsumer pick) {
        LinearLayout s = Ui.row(this);
        s.setBackground(Ui.round(Ui.a(Ui.fg, 22), 14)); s.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        TextView[] t = new TextView[n.length];
        java.util.function.IntConsumer paint = k -> { for (int i = 0; i < n.length; i++) {
            boolean o = i == k; t[i].setBackground(o ? Ui.round(Ui.fg, 11) : null); t[i].setTextColor(o ? Ui.bg : Ui.fg); t[i].setTypeface(o ? Ui.semi : Ui.med); t[i].setSelected(o);
        } };
        for (int i = 0; i < n.length; i++) {
            int k = i;
            t[i] = Ui.tv(this, n[i], 16, Ui.med, Ui.fg); t[i].setGravity(Gravity.CENTER); Ui.role(t[i], "android.widget.RadioButton");
            t[i].setOnClickListener(v -> { if (!t[k].isSelected()) { paint.accept(k); pick.accept(k); } });
            s.addView(t[i], new LinearLayout.LayoutParams(0, Ui.dp(44), 1));
        }
        paint.accept(on);
        return s;
    }

    private void guardSheet() {
        LinearLayout l = openSheet("Penjaga pace");
        l.addView(Ui.tv(this, "Kamu ditegur hanya kalau meleset lebih dari 15 detik per km selama 30 detik, paling sering tiap 1 menit.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 8));
        LinearLayout g = Ui.col(this); l.addView(g);
        stepper(g, "Target per km", "guardPace", 390, 180, 900, 5, x -> Fmt.pace(x), null);
        wide(l, "Pakai penjaga pace", true, () -> { pref.edit().putBoolean("guard", true).apply(); paintGoal(); goalSheet(); });
        wide(l, "Matikan", false, () -> { pref.edit().putBoolean("guard", false).apply(); paintGoal(); goalSheet(); });
    }

    private String ghostText(List<Db.Run> runs) {
        long g = pref.getLong("ghost", 0);
        if (g == 0) return "Mati";
        if (g > 0) { for (Db.Run r : runs) if (r.id == g) return Fmt.km(r.dist) + " km, " + Fmt.date(r.started, "d MMM yyyy"); return "Lari pilihanmu sudah dihapus"; }
        Db.Run r = RunService.autoGhost(runs, goalM());
        return r == null ? "Otomatis, belum ada lari yang cukup jauh" : "Otomatis: " + Fmt.pace(r.moving / r.dist) + " /km, " + Fmt.date(r.started, "d MMM yyyy");
    }

    private void ghostSheet(List<Db.Run> runs) {
        LinearLayout l = openSheet("Lawan rekor sendiri");
        l.addView(Ui.tv(this, "Selisih waktumu tampil di layar lari dan disebut tiap 1 km.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 4));
        wide(l, "Otomatis, lari tercepat", true, () -> ghost(-1));
        wide(l, "Matikan", false, () -> ghost(0));
        LinearLayout g = Ui.col(this);
        int n = 0;
        for (Db.Run r : runs) {
            if (r.dist < 1000 || n++ >= 20) continue;
            link(g, Fmt.km(r.dist) + " km, " + Fmt.pace(r.moving / r.dist) + " /km", Fmt.date(r.started, "EEEE, d MMM yyyy"), () -> ghost(r.id));
        }
        if (n == 0) return;
        l.addView(Ui.tv(this, "Atau pilih dari riwayat", 15, Ui.med, Ui.dim()), Ui.lp(-1, -2, 0, 18, 0, 4));
        l.addView(g);
    }

    private void ghost(long id) { pref.edit().putLong("ghost", id).apply(); paintGoal(); goalSheet(); }

    private Interval interval() { return new Interval(pref.getInt("ivRun", 120), pref.getInt("ivWalk", 60), pref.getInt("ivRep", 8)); }

    private boolean fine() { return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED; }

    private boolean gpsOn() { return getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER); }

    /** Panaskan GPS selama tab Lari terbuka supaya titik awal akurat. */
    private void warm(boolean on) {
        LocationManager lm = getSystemService(LocationManager.class);
        if (on && warm == null && RunService.live == null && fine()) {
            warm = new LocationListener() {
                @Override public void onLocationChanged(Location x) {
                    warmAcc = x.getAccuracy(); warmAt = RunService.now(); lastLat = x.getLatitude(); lastLon = x.getLongitude(); lastAcc = warmAcc;
                    if (homeMap != null && tab == 0) homeMap.dot(lastLat, lastLon, warmAcc);
                    gpsLine();
                }
                @Override public void onProviderEnabled(String p) { gpsLine(); }
                @Override public void onProviderDisabled(String p) { gpsLine(); }
            };
            warmFrom = RunService.now();
            sky(true);
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, warm, Looper.getMainLooper());
            assist();
        } else if (!on && warm != null) { lm.removeUpdates(warm); warm = null; warmAcc = -1; }
        gpsLine();
    }

    private long warmFrom;                     // kapan pemanasan GPS dimulai
    /** GPS sedang mencari tanpa hasil: jangan diputus saat pindah tab, karena mulai ulang berarti data orbit yang setengah terbaca hilang. */
    private boolean hunting() { return warm != null && warmAcc < 0 && RunService.now() - warmFrom < 5 * 60000; }

    private final Sky skyState = new Sky();
    private GnssStatus.Callback sky;
    /** Ikut mendengar laporan satelit supaya "mencari" punya angka. Tidak menyalakan GPS sendiri. */
    private void sky(boolean on) {
        LocationManager lm = getSystemService(LocationManager.class);
        if (on && sky == null && fine()) {
            sky = new GnssStatus.Callback() {
                float[] cn0 = new float[64]; boolean[] fix = new boolean[64];
                @Override public void onSatelliteStatusChanged(GnssStatus g) {
                    int n = g.getSatelliteCount();
                    if (n > cn0.length) { cn0 = new float[n]; fix = new boolean[n]; }
                    for (int i = 0; i < n; i++) { cn0[i] = g.getCn0DbHz(i); fix[i] = g.usedInFix(i); }
                    if (skyState.read(cn0, fix, n)) android.util.Log.d("jejak", "satelit dipakai " + skyState.used + ", kuat " + skyState.strong + ", terdengar " + skyState.heard + " dari " + n);
                }
            };
            lm.registerGnssStatusCallback(getMainExecutor(), sky);
        } else if (!on && sky != null) { lm.unregisterGnssStatusCallback(sky); sky = null; skyState.reset(); }
    }
    private String satWord() { return skyState.word(); }
    private String satTip() { String t = skyState.tip(gpsCold(), online()); return t.isEmpty() ? "" : " " + t; }

    /** Posisi GPS terakhir di HP lebih dari 4 jam lalu: data orbit sudah basi, posisi pertama akan lama. */
    private boolean gpsCold() {
        try {
            Location l = getSystemService(LocationManager.class).getLastKnownLocation(LocationManager.GPS_PROVIDER);
            return l == null || System.currentTimeMillis() - l.getTime() > 4 * 3600000L;
        } catch (SecurityException e) { return true; }
    }

    private boolean online() {
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkCapabilities c = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    /**
     * Minta sistem mengunduh data orbit satelit (XTRA) dan jam, supaya posisi pertama keluar dalam detik.
     * Hanya berguna kalau ada internet dan data orbit basi. Paling sering sekali per 30 menit.
     */
    private void assist() {
        if (!fine() || !online() || !gpsCold()) return;
        long n = System.currentTimeMillis();
        if (n - pref.getLong("assistAt", 0) < 30 * 60000L) return;
        pref.edit().putLong("assistAt", n).apply();
        LocationManager lm = getSystemService(LocationManager.class);
        for (String c : new String[]{"force_time_injection", "force_psds_injection"})
            try { lm.sendExtraCommand(LocationManager.GPS_PROVIDER, c, null); } catch (RuntimeException e) { android.util.Log.w("jejak", "bantuan gps " + c + ": " + e); }
        android.util.Log.d("jejak", "bantuan gps diminta");
    }

    private android.net.ConnectivityManager.NetworkCallback netWatch;
    /** Begitu HP tersambung internet selama aplikasi terbuka, langsung minta data orbit. */
    private void netWatch(boolean on) {
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        if (cm == null) return;
        if (on && netWatch == null) {
            netWatch = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(android.net.Network net, android.net.NetworkCapabilities c) {
                    if (c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) h.post(MainActivity.this::assist);
                }
            };
            cm.registerDefaultNetworkCallback(netWatch);
        } else if (!on && netWatch != null) { cm.unregisterNetworkCallback(netWatch); netWatch = null; }
    }

    private LocationListener near;
    /** Selama satelit belum dapat, titik di peta bergerak memakai posisi Wi-Fi dan jaringan. Tidak dipakai untuk jarak atau garis. */
    private void nearby() {
        RunService s = RunService.live;
        boolean on = shown && fine() && (s != null ? s.eng.pts.isEmpty() && s.eng.state != RunEngine.PAUSED : warm != null && !(warmAcc > 0 && RunService.now() - warmAt < 5000));
        if (on == (near != null)) return;
        LocationManager lm = getSystemService(LocationManager.class);
        if (!on) { lm.removeUpdates(near); near = null; return; }
        String p = lm.hasProvider(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER : LocationManager.NETWORK_PROVIDER;
        if (!lm.hasProvider(p)) return;
        near = new LocationListener() {
            @Override public void onLocationChanged(Location x) {
                if (near != this || RunService.live != null && !RunService.live.eng.pts.isEmpty()) return;
                nowPos = true; lastLat = x.getLatitude(); lastLon = x.getLongitude(); lastAcc = x.hasAccuracy() ? x.getAccuracy() : 100;
                if (homeMap != null && tab == 0) homeMap.dot(lastLat, lastLon, lastAcc);
                if (recView != null) rMap.dot(lastLat, lastLon, lastAcc);
            }
            @Override public void onProviderEnabled(String q) { }
            @Override public void onProviderDisabled(String q) { }
        };
        lm.requestLocationUpdates(p, 2000, 0, near, Looper.getMainLooper());
    }

    private String gpsWord() {
        return warmAcc > 0 && RunService.now() - warmAt < 5000 ? "Siap, akurasi " + Math.round(warmAcc) + " m" : satWord() + "." + satTip() + " Boleh mulai sekarang: jarak dihitung dari langkahmu dulu, garisnya menyusul.";
    }

    private void gpsLine() {
        if (readyGps != null) readyGps.setText(gpsWord());
        if (gpsText == null) return;
        boolean live = RunService.live != null, ok = warmAcc > 0 && RunService.now() - warmAt < 5000;
        startBtn.setText(live ? "Lihat" : "Mulai");
        gpsText.setVisibility(live || fine() ? View.VISIBLE : View.GONE);
        gpsText.setText(live ? Fmt.km(RunService.live.eng.dist) + " km sudah tercatat" : !gpsOn() ? "Lokasi di HP masih mati"
                : !ok ? satWord() : warmAcc > 20 ? "GPS lemah, akurasi " + Math.round(warmAcc) + " m" : "GPS siap");
        mapLine();
    }

    private boolean opening;                 // baru menekan Mulai: layar lari dibuka begitu pencatat hidup

    private void tryStart() {
        if (!fine()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACTIVITY_RECOGNITION}, 1);
            return;
        }
        if (!gpsOn()) {
            message("Lokasi masih mati", "Nyalakan Lokasi di setelan HP, lalu kembali ke sini. GPS tetap jalan tanpa internet.", "Buka setelan Lokasi",
                    () -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)), null, null);
            return;
        }
        // Sekali saja: hitung langkah untuk irama lari. Ditolak pun lari tetap jalan.
        if (checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED && !pref.getBoolean("askedSteps", false)) {
            pref.edit().putBoolean("askedSteps", true).apply();
            requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, 4);
            return;
        }
        ready();
    }

    // Acuan: AllTrails https://mobbin.com/screens/f36ef07b-2f3b-4885-af24-0735c8f28fce (lembar konfirmasi dengan ringkasan),
    // Nike Run Club https://mobbin.com/screens/d0868308-8a3a-4d5b-8fea-c7d55ba85cfa (tujuan lari terlihat sebelum mulai)
    private void ready() {
        LinearLayout l = openSheet("Siap lari?");
        LinearLayout g = Ui.col(this); l.addView(g, Ui.lp(-1, -2, 0, 0, 0, 8));
        readyGps = Ui.tv(this, gpsWord(), 16, Ui.reg, Ui.dim()); row(g, "GPS", readyGps);
        String u = goalUnit.getText().toString(); boolean plan = target == PLAN || target == INTERVAL;
        row(g, "Target", Ui.tv(this, goalBig.getText() + (u.isEmpty() ? "" : " " + u) + (plan ? ". " + goalSub.getText() : ""), 16, Ui.reg, Ui.dim()));
        Db.Way w = Db.get(this).way(pref.getLong("way", 0));
        if (w != null && !plan) row(g, "Rute", Ui.tv(this, w.name + ", " + Fmt.km1(w.dist) + " km", 16, Ui.reg, Ui.dim()));
        for (Mission m : weekMissions()) if (!m.done) { row(g, "Misi minggu ini", Ui.tv(this, m.title + ", baru " + m.note, 16, Ui.reg, Ui.dim())); break; }
        wide(l, "Mulai lari", true, () -> { closeSheet(); launch(); });
        wide(l, "Nanti dulu", false, this::closeSheet);
    }

    private void launch() {
        if (RunService.live != null) return;
        // GPS yang sudah mencari jangan dilepas dulu: dimulai ulang berarti satelit yang tertangkap hilang. Dilepas di openRec.
        Beat.stop = true; opening = true;
        int done = pref.getInt("planDone", 0);
        if (target == PLAN && done < Plan.TOTAL) RunService.begin(this, 0, Plan.session(done).toString(), true, -1);
        else RunService.begin(this, goalM(), target == INTERVAL ? interval().toString() : null, false, -1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == 3) { go(tab); if (audioOk() && recView != null) playAll(); return; }
        if (code == 5) {
            onbAsked = true; warm(tab == 0); coarse();
            if (onbView == null) return;
            if (onbNeed().isEmpty()) onboard(4, 1); else if (onbPaint != null) onbPaint.run();
            return;
        }
        if (code == 6) { warm(tab == 0); coarse(); return; }
        if (code == 4) { if (r.length > 0) tryStart(); return; }
        if (fine()) { if (code == 1) pref.edit().putBoolean("askedSteps", true).apply(); warm(tab == 0); tryStart(); }
        else if (r.length > 0) message("Butuh lokasi akurat", "Jarak dan rute dihitung dari GPS. Di setelan aplikasi, pilih Izin, Lokasi, lalu nyalakan lokasi akurat.", "Buka setelan aplikasi",
                () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))), null, null);
    }

    // ---------- Rute ----------
    // Acuan: AllTrails https://mobbin.com/screens/f276aa77-873a-4603-abce-e60ee1bf7983, Strava https://mobbin.com/screens/8d0a1161-6a16-4090-a309-d94725f60ae3

    private void routeSheet() {
        LinearLayout l = openSheet("Rute");
        List<Db.Way> ways = Db.get(this).ways();
        long cur = pref.getLong("way", 0);
        if (ways.isEmpty()) l.addView(Ui.tv(this, "Rute adalah jalur yang kamu rencanakan sebelum lari. Nanti kamu diberi tahu kalau keluar jalur. Lari yang sudah lewat ada di tab Riwayat.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 6));
        LinearLayout g = Ui.col(this);
        for (Db.Way w : ways) link(g, w.name, Fmt.km(w.dist) + " km" + (w.id == cur ? ", dipakai" : ""), () -> waySheet(w));
        l.addView(g);
        wide(l, "Gambar rute di peta", true, () -> {
            // Tanpa tahu tempatnya, peta gambar hanya akan kosong.
            if (Double.isNaN(lastLat) && seen() == null && (homeMap == null || homeMap.zoom() < 9)) citySheet(this::openBuilder); else { closeSheet(); openBuilder(); }
        });
        List<Db.Run> old = new ArrayList<>(); for (Db.Run r : Db.get(this).runs()) if (r.dist >= 500 && old.size() < 20) old.add(r);
        if (!old.isEmpty()) wide(l, "Ambil dari lari yang lalu", false, () -> {
            LinearLayout q = openSheet("Pilih lari"), o = Ui.col(this); q.addView(o);
            for (Db.Run r : old) link(o, Fmt.km(r.dist) + " km", Fmt.date(r.started, "EEEE, d MMM yyyy"), () -> {
                List<RunEngine.Pt> p = Db.get(this).points(r.id);
                if (p.size() < 2) { toast("Lari ini tidak punya garis rute", null, null); return; }
                double[] ll = new double[p.size() * 2];
                for (int i = 0; i < p.size(); i++) { ll[i * 2] = p.get(i).lat; ll[i * 2 + 1] = p.get(i).lon; }
                saveWay(ll, r.dist, "", null);
            });
        });
        if (cur != 0) wide(l, "Lari tanpa rute", false, () -> useWay(0));
    }

    private void useWay(long id) { pref.edit().putLong("way", id).apply(); closeSheet(); if (homeMap != null) homeMap.route = null; go(tab); }

    private void waySheet(Db.Way w) {
        LinearLayout l = openSheet(w.name);
        l.addView(Ui.tv(this, Fmt.km(w.dist) + " km. Kamu diberi tahu kalau keluar lebih dari 70 m dari rute.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 12));
        MapView m = new MapView(this); m.still = true; m.route = w.ll; m.fit(w.ll); m.setContentDescription("Peta rute"); clip(m, 18);
        l.addView(m, Ui.lp(-1, Ui.dp(220), 0, 0, 0, 4));
        wide(l, "Pakai untuk lari", true, () -> useWay(w.id));
        wide(l, "Hapus rute", false, () -> {
            boolean on = pref.getLong("way", 0) == w.id;
            Db.get(this).dropWay(w.id); useWay(on ? 0 : pref.getLong("way", 0));
            toast("Rute dihapus", "Urungkan", () -> { w.id = 0; Db.get(this).saveWay(w); if (on) pref.edit().putLong("way", w.id).apply(); go(tab); });
        });
    }

    private void saveWay(double[] ll, double dist, String name, Runnable then) {
        LinearLayout l = openSheet("Simpan rute");
        EditText e = input("Nama rute", name, 40);
        l.addView(e, Ui.lp(-1, -2, 0, 0, 0, 4));
        java.util.function.Consumer<Boolean> save = use -> {
            Db.Way w = new Db.Way(); String n = e.getText().toString().trim();
            w.name = n.isEmpty() ? "Rute " + (Db.get(this).ways().size() + 1) : n; w.ll = ll; w.dist = dist;
            long id = Db.get(this).saveWay(w);
            closeSheet(); if (then != null) then.run();
            if (use) useWay(id);
            toast(use ? "Rute dipakai untuk lari berikutnya" : "Rute tersimpan", null, null);
        };
        wide(l, "Simpan dan pakai", true, () -> save.accept(true));
        wide(l, "Simpan saja", false, () -> save.accept(false));
    }

    private void openBuilder() {
        if (detail != null) return;
        FrameLayout f = new FrameLayout(this); f.setBackgroundColor(Ui.bg); f.setClickable(true);
        MapView m = new MapView(this); m.padTop = topIn; m.follow = false;
        // Buka di bagian peta yang sedang dilihat, lalu posisi, lalu kota pilihan.
        double[] was = seen(); boolean known = !Double.isNaN(lastLat), look = homeMap != null && homeMap.zoom() >= 9 && !homeMap.follow;
        double atLat = look ? homeMap.lat() : known ? lastLat : was != null ? was[0] : homeMap != null ? homeMap.lat() : -7.2;
        double atLon = look ? homeMap.lon() : known ? lastLon : was != null ? was[1] : homeMap != null ? homeMap.lon() : 110.4;
        m.center(atLat, atLon, 12); m.fly(atLat, atLon, 15);
        m.dotLat = lastLat; m.dotLon = lastLon; m.dotAcc = 0;
        f.addView(m, new FrameLayout.LayoutParams(-1, -1));
        f.addView(lid(), new FrameLayout.LayoutParams(-1, topIn));
        List<double[]> stops = new ArrayList<>(), legs = new ArrayList<>();
        boolean[] snap = {true}; int[] busy = {0};

        ImageView back = tool(R.drawable.ic_back, "Kembali", Ui.fg, this::onBackPressed); back.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52)); bp.setMargins(Ui.dp(16), topIn + Ui.dp(8), 0, 0); f.addView(back, bp);
        TextView get = pill(""); get.setTextColor(Ui.bg); get.setBackground(Ui.round(Ui.fg, 22)); get.setVisibility(View.GONE);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-2, Ui.dp(44), Gravity.TOP | Gravity.END); gp.setMargins(0, topIn + Ui.dp(12), Ui.dp(16), 0); f.addView(get, gp);

        LinearLayout p = Ui.col(this); p.setBackground(top(Ui.bg)); p.setClickable(true); p.setPadding(Ui.dp(24), Ui.dp(18), Ui.dp(24), botIn + Ui.dp(14));
        LinearLayout hd = Ui.row(this);
        LinearLayout nb = Ui.row(this); nb.setGravity(Gravity.BOTTOM);
        TextView km = Ui.tv(this, "0,00", 52, Ui.semi, Ui.fg); km.setLineSpacing(0, 1); nb.addView(km); nb.addView(Ui.tv(this, "km", 20, Ui.med, Ui.dim()), Ui.lp(-2, -2, 6, 0, 0, 8));
        hd.addView(nb, Ui.w(1));
        ImageView undo = Ui.icon(this, R.drawable.ic_undo, Ui.fg); undo.setBackground(Ui.round(Ui.a(Ui.fg, 26), 26)); undo.setContentDescription("Hapus titik terakhir"); Ui.role(undo, "android.widget.Button"); Ui.press(undo);
        hd.addView(undo, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        p.addView(hd);
        TextView info = Ui.tv(this, "", 15, Ui.reg, Ui.dim()); p.addView(info, Ui.lp(-1, -2, 0, 0, 0, 4));
        LinearLayout sr = row(p, "Ikuti jalan", null); p.removeView(sr); Ui.Switch sw = new Ui.Switch(this, true); sr.addView(sw); Ui.role(sr, "android.widget.Switch"); sr.setStateDescription("Nyala");
        sr.setOnClickListener(v -> { snap[0] = !snap[0]; sw.set(snap[0], true); sr.setStateDescription(snap[0] ? "Nyala" : "Mati"); });
        p.addView(sr);
        LinearLayout act = Ui.row(this);
        TextView close = Ui.button(this, "Ke titik awal", Ui.a(Ui.fg, 30), Ui.fg, 54), save = Ui.button(this, "Simpan", Ui.AC, Ui.INK, 54);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, Ui.dp(54), 1); cp.rightMargin = Ui.dp(10); act.addView(close, cp); act.addView(save, new LinearLayout.LayoutParams(0, Ui.dp(54), 1));
        p.addView(act, Ui.lp(-1, -2, 0, 4, 0, 0));
        f.addView(dock(m, p, null), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        java.util.function.Supplier<double[]> all = () -> {
            int n = 0; for (double[] q : legs) n += q.length; double[] o = new double[n]; n = 0;
            for (double[] q : legs) { System.arraycopy(q, 0, o, n, q.length); n += q.length; }
            return o;
        };
        String[] note = {null}, lack = {null}; boolean[] first = {false};
        Runnable paint = () -> {
            double[] o = all.get(); m.route = o.length > 0 ? o : null;
            double[] s = new double[stops.size() * 2]; for (int i = 0; i < stops.size(); i++) { s[i * 2] = stops.get(i)[0]; s[i * 2 + 1] = stops.get(i)[1]; }
            m.stops = s; m.invalidate();
            km.setText(Fmt.km(Route.length(o)));
            info.setText(busy[0] > 0 ? "Mencari jalan" : note[0] != null ? note[0] : lack[0] != null ? lack[0] : stops.isEmpty() ? "Ketuk peta untuk titik awal" : stops.size() == 1 ? "Ketuk titik berikutnya" : "Ketuk lagi untuk menyambung");
            boolean ok = stops.size() > 1; for (View v : new View[]{close, save}) { v.setEnabled(ok); v.setAlpha(ok ? 1 : 0.4f); }
            undo.setEnabled(!stops.isEmpty()); undo.setAlpha(stops.isEmpty() ? 0.4f : 1);
        };
        m.tap = (la, lo) -> {
            note[0] = null; stops.add(new double[]{la, lo});
            if (stops.size() > 1) {
                double[] a = stops.get(stops.size() - 2), b = stops.get(stops.size() - 1), flat = {a[0], a[1], b[0], b[1]};
                legs.add(flat);
                if (snap[0]) {
                    busy[0]++;
                    roads.execute(() -> {
                        double[] r = null;
                        // Titik sebelumnya mungkin baru saja digeser ke jalan, jadi dibaca di sini.
                        try { Route.Net n = net(a, b); r = n == null ? null : n.path(a[0], a[1], b[0], b[1]); } catch (RuntimeException e) { android.util.Log.w("jejak", "jalur", e); }
                        double[] q = r;
                        h.post(() -> {
                            busy[0]--; int i = -1; for (int k = 0; k < legs.size(); k++) if (legs.get(k) == flat) i = k;
                            if (i >= 0 && q != null && q.length >= 4) { legs.set(i, q); if (i == 0) { a[0] = q[0]; a[1] = q[1]; } b[0] = q[q.length - 2]; b[1] = q[q.length - 1]; }
                            else if (i >= 0) note[0] = "Jalannya tidak ada di peta, jadi ditarik lurus";
                            paint.run();
                        });
                    });
                }
            }
            paint.run();
        };
        undo.setOnClickListener(v -> { note[0] = null; if (!legs.isEmpty()) legs.remove(legs.size() - 1); if (!stops.isEmpty()) stops.remove(stops.size() - 1); paint.run(); });
        close.setOnClickListener(v -> m.tap.at(stops.get(0)[0], stops.get(0)[1]));
        save.setOnClickListener(v -> { if (busy[0] == 0) { double[] o = all.get(); saveWay(o, Route.length(o), "", () -> { leave = null; closeDetail(); }); } });
        MapStore ms = MapStore.get(this);
        builderMap = () -> {
            List<Long> need = m.missing(); int left = ms.left;
            get.setVisibility(left > 0 || !need.isEmpty() && ms.link() > 0 ? View.VISIBLE : View.GONE);
            get.setText(left > 0 ? "Mengunduh peta, sisa " + left : "Unduh peta di layar ini, " + mb(need));
            // Peta jalan pertama diunduh sendiri kalau ada Wi-Fi.
            if (!first[0] && !need.isEmpty() && need.size() < 40 && m.zoom() > 14.5 && ms.auto()) { first[0] = true; ms.fetch(need); }
            lack[0] = need.isEmpty() ? null : ms.left > 0 ? "Peta jalan sedang diunduh, tunggu sebentar" : ms.link() == 0 ? "Peta jalan di sini belum ada. Sambungkan internet sekali untuk mengunduhnya." : "Peta jalan di sini belum diunduh";
            paint.run();
        };
        get.setOnClickListener(v -> { if (ms.left == 0) { ms.fetch(m.missing()); builderMap.run(); } });
        m.moved = () -> { if (builderMap != null) builderMap.run(); };
        h.postDelayed(m.moved, 400);
        paint.run();
        leave = () -> stops.size() > 1;
        showOver(f);
    }

    private java.util.function.BooleanSupplier leave;  // true = ada rute yang belum disimpan
    private Runnable builderMap;
    private final java.util.concurrent.ExecutorService roads = java.util.concurrent.Executors.newSingleThreadExecutor();
    private Set<Long> netKeys = new HashSet<>();
    private Route.Net netNow;

    /** Jaringan jalan di sekitar dua titik. Dipakai lagi selama petaknya sama. null kalau terlalu jauh atau petanya belum ada. */
    private Route.Net net(double[] a, double[] b) {
        int n = 1 << 14; double x0 = Math.min(MapTile.wx(a[1]), MapTile.wx(b[1])) * n - 0.25, x1 = Math.max(MapTile.wx(a[1]), MapTile.wx(b[1])) * n + 0.25, y0 = Math.min(MapTile.wy(a[0]), MapTile.wy(b[0])) * n - 0.25, y1 = Math.max(MapTile.wy(a[0]), MapTile.wy(b[0])) * n + 0.25;
        if (((int) x1 - (int) x0 + 1) * ((int) y1 - (int) y0 + 1) > 12) return null;
        Set<Long> k = new HashSet<>();
        for (int x = (int) x0; x <= (int) x1; x++) for (int y = (int) y0; y <= (int) y1; y++) if (MapStore.get(this).has(14, x, y)) k.add(MapStore.key(14, x, y));
        if (k.isEmpty()) return null;
        if (netNow != null && netKeys.containsAll(k)) return netNow;
        Route.Net q = new Route.Net();
        for (long t : k) { MapTile m = MapStore.get(this).tile(14, MapStore.kx(t), MapStore.ky(t)); if (m != null) q.add(m, MapStore.kx(t), MapStore.ky(t)); }
        netNow = q.link(); netKeys = k;
        return q;
    }

    private void showOver(FrameLayout f) {
        detail = f;
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
        if (ValueAnimator.areAnimatorsEnabled()) { f.setTranslationX(root.getWidth()); f.animate().translationX(0).setDuration(320).setInterpolator(Ui.OUT); }
    }

    static void clip(View v, int r) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View x, android.graphics.Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), Ui.dp(r)); } });
    }

    // ---------- Layar lari ----------
    // Acuan: AllTrails https://mobbin.com/screens/917b8dcf-2987-4652-be88-724bafc0c04e

    private void syncRun() {
        RunService s = RunService.live;
        if (s != null) { s.appVisible(true); openRec(false); return; }
        if (onbView != null) return;
        Db.Run r = Db.get(this).unfinished();
        if (r == null || askedResume) return;
        askedResume = true;
        if (r.dist < 20) { Db.get(this).drop(r.id); return; }
        message("Lari terakhir terputus", Fmt.km(r.dist) + " km, " + Fmt.time(r.moving) + " sudah tersimpan. Lanjutkan pencatatannya?", "Lanjutkan lari",
                () -> { if (!fine() || !gpsOn()) { askedResume = false; tryStartResume(); } else { opening = true; RunService.begin(this, 0, null, false, r.id); } }, "Simpan sebagai selesai", () -> {
                    List<RunEngine.Pt> pts = Db.get(this).points(r.id);
                    Db.get(this).finish(r.id, pts, r.dist, r.moving, -1);
                    go(tab); openDetail(r.id);
                });
    }

    private void tryStartResume() {
        if (!fine()) requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 2);
        else startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
    }

    private final List<TextView> rMain = new ArrayList<>(), rSoft = new ArrayList<>();
    private final List<ImageView> rIcons = new ArrayList<>();
    private int rTint = -1;

    private TextView rText(String s, float sp, android.graphics.Typeface t, boolean main) { TextView v = Ui.tv(this, s, sp, t, Ui.fg); (main ? rMain : rSoft).add(v); return v; }

    private void openRec(boolean anim) {
        if (recView != null || RunService.live == null) return;
        opening = false; warm(false);
        RunService s = RunService.live;
        rMain.clear(); rSoft.clear(); rIcons.clear(); rTint = -1;
        FrameLayout f = new FrameLayout(this); f.setBackgroundColor(Ui.bg); f.setClickable(true);
        rMap = new MapView(this); rMap.live = true; rMap.padTop = topIn + Ui.dp(52); rMap.pts = s.eng.pts; rMap.route = s.way; rMap.setContentDescription("Peta rute lari");
        if (homeMap != null && homeMap.placed()) rMap.copy(homeMap);
        if (!Double.isNaN(lastLat)) rMap.dot(lastLat, lastLon, lastAcc);
        f.addView(rMap, new FrameLayout.LayoutParams(-1, -1));

        f.addView(lid(), new FrameLayout.LayoutParams(-1, topIn));
        ImageView down = tool(R.drawable.ic_down, "Kecilkan", Ui.fg, this::closeRec); down.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52)); dp.setMargins(Ui.dp(16), topIn + Ui.dp(8), 0, 0); f.addView(down, dp);
        rStatus = pill("");
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, Ui.dp(44), Gravity.TOP | Gravity.END); sp.setMargins(0, topIn + Ui.dp(12), Ui.dp(16), 0); f.addView(rStatus, sp);

        rWait = Ui.tv(this, "", 16, Ui.med, Ui.fg); rWait.setBackground(Ui.round(Ui.over(), 18)); rWait.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(-1, -2); wp.setMargins(Ui.dp(16), topIn + Ui.dp(70), Ui.dp(16), 0); f.addView(rWait, wp);

        LinearLayout p = Ui.col(this); p.setClickable(true); p.setPadding(Ui.dp(24), Ui.dp(16), Ui.dp(24), botIn + Ui.dp(16)); rPanel = p;
        LinearLayout d = Ui.row(this); d.setGravity(Gravity.BOTTOM);
        rDist = rText("", 88, Ui.semi, true); rDist.setLetterSpacing(-0.03f); rDist.setLineSpacing(0, 1);
        d.addView(rDist); d.addView(rText("km", 26, Ui.med, false), Ui.lp(-2, -2, 8, 0, 0, 15));
        p.addView(d);
        LinearLayout st = Ui.row(this);
        rTime = rStat(st, "Waktu"); rPace = rStat(st, "Pace kini"); rAvg = rStat(st, "Rata-rata");
        p.addView(st, Ui.lp(-1, -2, 0, 4, 0, 0));

        rBar = null; rTarget = null;
        if (s.target > 0 || s.iv != null) {
            rBar = new Ui.Bar(this); p.addView(rBar, Ui.lp(-1, Ui.dp(8), 0, 16, 0, 0));
            rTarget = rText("", s.target > 0 ? 16 : 22, s.target > 0 ? Ui.med : Ui.semi, true); p.addView(rTarget, Ui.lp(-1, -2, 0, 8, 0, 0));
        }
        rGhost = rText("", 16, Ui.semi, true); p.addView(rGhost, Ui.lp(-1, -2, 0, 12, 0, 0));
        rSaver = rText("", 15, Ui.semi, true); rSaver.setGravity(Gravity.CENTER); rSaver.setBackground(Ui.round(Ui.a(Ui.fg, 34), 22)); Ui.role(rSaver, "android.widget.Button");
        rSaver.setOnClickListener(v -> { if (RunService.live != null) RunService.live.saver(!RunService.live.saver); });
        p.addView(rSaver, Ui.lp(-1, Ui.dp(44), 0, 12, 0, 0));
        p.addView(songRow(), Ui.lp(-1, Ui.dp(52), 0, 8, 0, 6));

        rRun = Ui.row(this); rRun.setGravity(Gravity.CENTER);
        ImageView lk = tool(R.drawable.ic_lock, "Kunci layar", Ui.INK, this::lock); lk.setBackground(Ui.round(Ui.a(Ui.INK, 40), 30));
        rRun.addView(lk, new LinearLayout.LayoutParams(Ui.dp(60), Ui.dp(60)));
        TextView pause = Ui.button(this, "Jeda", Ui.INK, Ui.PAPER, 92); pause.setTextSize(20);
        pause.setOnClickListener(v -> { if (RunService.live != null) RunService.live.toggle(); });
        rRun.addView(pause, Ui.lp(Ui.dp(92), Ui.dp(92), 36, 0, 36, 0));
        rRun.addView(sosBtn(), new LinearLayout.LayoutParams(Ui.dp(60), Ui.dp(60)));
        p.addView(rRun, new LinearLayout.LayoutParams(-1, Ui.dp(92)));

        // Selesai baru muncul saat dijeda, supaya tidak tertekan di saku.
        rStop = Ui.row(this);
        TextView fin = Ui.button(this, "Selesai", Ui.fg, Ui.bg, 64); fin.setTextSize(19); fin.setOnClickListener(v -> finishRun());
        TextView res = Ui.button(this, "Lanjut", Ui.AC, Ui.INK, 64); res.setTextSize(19); res.setOnClickListener(v -> { if (RunService.live != null) RunService.live.toggle(); });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, Ui.dp(64), 1); fp.rightMargin = Ui.dp(12);
        rStop.addView(fin, fp); rStop.addView(res, new LinearLayout.LayoutParams(0, Ui.dp(64), 1));
        p.addView(rStop, new LinearLayout.LayoutParams(-1, Ui.dp(92)));

        rHomeBox = Ui.row(this); rHomeBox.setBackground(Ui.round(Ui.over(), 20)); rHomeBox.setPadding(Ui.dp(12), 0, Ui.dp(16), 0);
        rArrow = new Ui.Arrow(this); rHomeBox.addView(rArrow, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
        rHome = Ui.tv(this, "", 15, Ui.med, Ui.fg); rHomeBox.addView(rHome, Ui.lp(-2, -2, 7, 0, 0, 0));
        f.addView(dock(rMap, p, rHomeBox), new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        recView = f;
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
        // Saat lari, tombol power langsung menampilkan layar ini tanpa buka kunci.
        setShowWhenLocked(true);
        paintRec();
        if (anim) slideIn(f, 320);
        coarse();
        if (RunService.live.countLeft() > 0) countdown();
    }

    private TextView rStat(LinearLayout r, String label) {
        LinearLayout c = Ui.col(this);
        TextView t = rText("", 26, Ui.semi, true); t.setMaxLines(1);
        c.addView(t); c.addView(rText(label, 14, Ui.med, false), Ui.lp(-1, -2, 0, 2, 0, 0));
        r.addView(c, Ui.w(1));
        return t;
    }

    /** Panel kuning = sedang mencatat, panel polos = dijeda. Terlihat sekilas tanpa membaca. */
    private void tint(boolean run) {
        if (rTint == (run ? 1 : 0)) return;
        rTint = run ? 1 : 0;
        int main = run ? Ui.INK : Ui.fg, soft = run ? Ui.a(Ui.INK, 215) : Ui.dim();
        rPanel.setBackground(top(run ? Ui.AC : Ui.bg));
        for (TextView t : rMain) t.setTextColor(main);
        for (TextView t : rSoft) t.setTextColor(soft);
        for (ImageView i : rIcons) i.setImageTintList(android.content.res.ColorStateList.valueOf(main));
        rSaver.setBackground(Ui.round(Ui.a(main, 34), 22));
        if (rBar != null) { rBar.on = run ? Ui.INK : Ui.ac(); rBar.off = Ui.a(main, 45); rBar.invalidate(); }
        rRun.setVisibility(run ? View.VISIBLE : View.GONE); rStop.setVisibility(run ? View.GONE : View.VISIBLE);
    }

    private TextView rWait;
    private long mapAt;

    private void paintRec() {
        RunService s = RunService.live;
        if (recView == null || s == null) return;
        long n = RunService.now();
        tint(s.eng.state != RunEngine.PAUSED);
        rDist.setText(Fmt.km(s.eng.dist)); rDist.setTextSize(s.eng.dist >= 100000 ? 72 : 88);
        rTime.setText(Fmt.time(s.eng.moving(n))); rPace.setText(Fmt.pace(s.paceNow(n))); rAvg.setText(Fmt.pace(s.eng.avgPace(n)));
        rStatus.setText(s.status());
        // Waktu sudah jalan tapi garis belum bisa digambar: jelaskan, jangan biarkan peta tampak kosong.
        boolean wait = s.eng.pts.isEmpty() && s.eng.state != RunEngine.PAUSED;
        rWait.setVisibility(wait ? View.VISIBLE : View.GONE);
        if (wait) rWait.setText(s.gpsDisabled() ? "Lokasi di HP mati, jadi jarak belum bisa dihitung." : satWord() + "." + satTip() + (s.hasStep ? " Jarak dihitung dari langkahmu dulu, garisnya menyusul." : " Waktu sudah jalan, garis larimu mulai digambar begitu GPS dapat."));
        paintSong();
        double[] hm = s.eng.home();
        // Di dekat titik awal panahnya tidak berguna.
        rHomeBox.setVisibility(hm != null && hm[0] >= 50 ? View.VISIBLE : View.GONE);
        if (hm != null) { rArrow.deg = (float) hm[1]; rArrow.invalidate(); rHome.setText("Titik awal " + (hm[0] >= 1000 ? Fmt.km1(hm[0]) + " km" : Math.round(hm[0] / 10) * 10 + " m")); }
        List<String> cue = new ArrayList<>();
        if (s.ghost != null) {
            Integer ld = s.lead();
            cue.add(ld != null ? Coach.leadText(ld) + " dari " + s.ghostName : s.eng.dist < 100 ? "Lawan: lari " + s.ghostName : "Sudah melewati jarak lari " + s.ghostName);
        }
        int spm = s.spm();
        if (spm > 0) cue.add(spm + " langkah per menit");
        rGhost.setText(String.join("\n", cue)); rGhost.setVisibility(cue.isEmpty() ? View.GONE : View.VISIBLE);
        rSaver.setVisibility(s.saver || s.batt < 30 ? View.VISIBLE : View.GONE);
        rSaver.setText(s.saver ? "Hemat baterai nyala, ketuk untuk mematikan" : "Baterai " + s.batt + "%. Nyalakan hemat baterai");
        if (rBar != null && s.iv != null) {
            long m = s.eng.moving(n);
            int p = s.iv.phase(m);
            if (p < 0) { rBar.set(1); rTarget.setText("Interval selesai"); }
            else {
                long len = (Interval.isRun(p) ? s.iv.run : s.iv.walk) * 1000L;
                rBar.set(1 - s.iv.left(m) / (double) len);
                rTarget.setText(s.phaseText() + ", ke-" + Interval.rep(p) + " dari " + s.iv.reps);
            }
        } else if (rBar != null) {
            rBar.set(s.eng.dist / s.target);
            double left = s.target - s.eng.dist;
            rTarget.setText(left <= 0 ? "Target " + Math.round(s.target / 1000) + " km tercapai" : Fmt.km(left + 9) + " km lagi ke target " + Math.round(s.target / 1000) + " km");
        }
        if (!s.eng.pts.isEmpty()) {
            RunEngine.Pt q = s.eng.pts.get(s.eng.pts.size() - 1);
            lastLat = q.lat; lastLon = q.lon;
            rMap.dot(q.lat, q.lon, 0);
            MapStore ms = MapStore.get(this);
            if (n - mapAt > 60000 && ms.left == 0 && ms.auto()) { mapAt = n; ms.fetch(ms.around(q.lat, q.lon)); }
        }
    }

    private View sosBtn() {
        TextView t = Ui.tv(this, "SOS", 17, Ui.semi, Ui.INK); t.setGravity(Gravity.CENTER); t.setBackground(Ui.round(Ui.a(Ui.INK, 40), 30));
        t.setContentDescription("Siapkan SMS darurat"); Ui.role(t, "android.widget.Button");
        t.setOnClickListener(v -> sos()); // jalur untuk pembaca layar; sentuhan biasa ditangani di bawah
        boolean[] fired = {false};
        Runnable go = () -> { fired[0] = true; t.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); t.setBackground(Ui.round(Ui.a(Ui.INK, 40), 30)); t.setTextColor(Ui.INK); sos(); };
        t.setOnTouchListener((v, e) -> {
            int k = e.getActionMasked();
            if (k == MotionEvent.ACTION_DOWN) { fired[0] = false; t.setBackground(Ui.round(Ui.INK, 30)); t.setTextColor(Ui.PAPER); h.postDelayed(go, 1200); }
            else if ((k == MotionEvent.ACTION_UP || k == MotionEvent.ACTION_CANCEL) && !fired[0]) { h.removeCallbacks(go); t.setBackground(Ui.round(Ui.a(Ui.INK, 40), 30)); t.setTextColor(Ui.INK); toast("Tahan tombol SOS untuk menyiapkan SMS darurat", null, null); }
            return true;
        });
        return t;
    }

    /** Siapkan SMS berisi lokasi. Pengguna sendiri yang menekan kirim, jadi tidak perlu izin SMS. */
    private void sos() {
        String at = Double.isNaN(lastLat) ? "Posisi belum didapat GPS." : String.format(Locale.US, "Posisi saya: https://maps.google.com/?q=%.5f,%.5f", lastLat, lastLon);
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(pref.getString("sosNum", ""))))
                .putExtra("sms_body", "Saya sedang lari dan butuh bantuan. " + at + " Pukul " + Fmt.date(System.currentTimeMillis(), "HH.mm") + ".");
        Runnable run = () -> { try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Tidak ada aplikasi SMS di HP ini", null, null); } };
        android.app.KeyguardManager k = getSystemService(android.app.KeyguardManager.class);
        if (!k.isKeyguardLocked()) { run.run(); return; }
        k.requestDismissKeyguard(this, new android.app.KeyguardManager.KeyguardDismissCallback() { @Override public void onDismissSucceeded() { run.run(); } });
    }

    private void lock() {
        if (recView == null || lockView != null) return;
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Ui.a(Ui.bg, 120)); f.setClickable(true);
        LinearLayout p = Ui.col(this);
        p.setBackground(Ui.round(Ui.fg, 26)); p.setPadding(Ui.dp(22), Ui.dp(18), Ui.dp(22), Ui.dp(18));
        TextView t = Ui.tv(this, "Tahan 1 detik untuk membuka", 17, Ui.semi, Ui.bg); t.setGravity(Gravity.CENTER);
        p.addView(t, new LinearLayout.LayoutParams(-1, -2));
        Ui.Bar b = new Ui.Bar(this); p.addView(b, Ui.lp(-1, Ui.dp(6), 0, 12, 0, 0));
        ValueAnimator[] a = new ValueAnimator[1];
        Runnable open = () -> { if (lockView != null) { root.removeView(lockView); lockView = null; } };
        p.setContentDescription("Buka kunci layar"); Ui.role(p, "android.widget.Button");
        p.setOnClickListener(v -> open.run()); // jalur untuk pembaca layar; sentuhan biasa ditangani di bawah
        p.setOnTouchListener((v, e) -> {
            int k = e.getActionMasked();
            if (k == MotionEvent.ACTION_DOWN) {
                h.postDelayed(open, 1000);
                a[0] = ValueAnimator.ofFloat(0, 1); a[0].setDuration(1000); a[0].setInterpolator(null);
                a[0].addUpdateListener(x -> b.set((float) x.getAnimatedValue())); a[0].start();
            } else if (k == MotionEvent.ACTION_UP || k == MotionEvent.ACTION_CANCEL) { h.removeCallbacks(open); if (a[0] != null) a[0].cancel(); b.set(0); }
            return true;
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(Ui.dp(20), 0, Ui.dp(20), botIn + Ui.dp(16));
        f.addView(p, lp);
        lockView = f;
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
    }

    private void countdown() {
        if (countView != null) return;
        TextView t = Ui.tv(this, "", 180, Ui.semi, Ui.ac());
        t.setGravity(Gravity.CENTER); t.setBackgroundColor(Ui.bg); t.setContentDescription("Lewati hitung mundur");
        t.setOnClickListener(v -> { if (RunService.live != null) RunService.live.go(); });
        countView = t;
        root.addView(t, new FrameLayout.LayoutParams(-1, -1));
        h.post(new Runnable() {
            int last;
            @Override public void run() {
                long left = RunService.live == null ? 0 : RunService.live.countLeft();
                if (left <= 0 || countView != t) { root.removeView(t); if (countView == t) countView = null; paintRec(); return; }
                int n = (int) ((left + 999) / 1000);
                if (n != last) { last = n; t.setText("" + n); }
                h.postDelayed(this, 60);
            }
        });
    }

    private void closeRec() {
        if (recView == null) return;
        View v = recView; recView = null;
        setShowWhenLocked(false);
        slideOut(v);
        go(tab);
    }

    private void finishRun() {
        if (RunService.live == null) return;
        long id = RunService.live.finish();
        askedResume = true;
        View v = recView; recView = null;
        setShowWhenLocked(false);
        go(tab);
        if (id >= 0) { openDetail(id); if (v != null) root.removeView(v); shoeWarn(id); earned(id);
            Db.Run r = Db.get(this).run(id); // lari pendek tidak punya cukup rute untuk ditayangkan
            if (r != null && r.dist > 300 && fly == null && pref.getBoolean("putarUlang", true) && ValueAnimator.areAnimatorsEnabled()) { List<RunEngine.Pt> q = Db.get(this).points(id); if (q.size() > 1) fly = new FlyUi(this, r, q); }
        }
        else { if (v != null) slideOut(v); toast("Kurang dari 20 meter, tidak disimpan", null, null); }
    }

    // ---------- Misi ----------
    // Acuan: Nike Run Club https://mobbin.com/screens/4bc7a245-92ea-4fb0-b0d4-6de9e5833adb (angka, batang, sisa waktu),
    // Duolingo https://mobbin.com/screens/9f9ad31c-ec4e-4a7c-98a0-764d40835315 (misi berkala dalam satu daftar)

    private List<Mission> weekMissions() {
        List<Db.Run> r = Db.get(this).runs(); long[] st = new long[r.size()]; double[] di = new double[r.size()];
        for (int i = 0; i < st.length; i++) { st[i] = r.get(i).started; di[i] = r.get(i).dist; }
        return Mission.week(st, di, pref.getInt("goal", 15), System.currentTimeMillis());
    }

    private View missions() {
        LinearLayout c = Ui.col(this); c.setPadding(Ui.dp(20), topIn + Ui.dp(18), Ui.dp(20), Ui.dp(78) + botIn);
        c.addView(title("Misi"));
        int left = 7 - (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7;
        c.addView(sub("Minggu ini", left == 1 ? "Hari terakhir, besok berganti" : "Sisa " + left + " hari, berganti tiap Senin"));
        LinearLayout g = Ui.col(this); c.addView(g, Ui.lp(-1, -2, 0, 6, 0, 0));
        for (Mission m : weekMissions()) mission(g, m);
        c.addView(sub("Tingkat", "Dihitung dari semua larimu"));
        LinearLayout t = Ui.col(this); c.addView(t, Ui.lp(-1, -2, 0, 6, 0, 0));
        List<Db.Run> r = Db.get(this).runs(); double[] di = new double[r.size()]; long[] b = new long[r.size()];
        for (int i = 0; i < b.length; i++) { di[i] = r.get(i).dist; b[i] = r.get(i).best1; }
        for (Mission m : Mission.levels(di, b)) mission(t, m);
        ScrollView s = new ScrollView(this); s.setVerticalScrollBarEnabled(false); s.addView(c); pageScroll = s;
        return lidded(s);
    }

    private void mission(LinearLayout g, Mission m) {
        LinearLayout r = row(g, m.title, Ui.tv(this, m.note + (m.levels > 0 ? ". Tingkat " + m.level + " dari " + m.levels : ""), 15, Ui.reg, Ui.dim()));
        Ui.Bar b = new Ui.Bar(this); b.set(m.part); ((LinearLayout) r.getChildAt(0)).addView(b, Ui.lp(-1, Ui.dp(8), 0, 10, 0, 4));
        if (m.runKm < 0 || m.levels > 0 && m.runKm == 0 || RunService.live != null) return;
        TextView go = Ui.tv(this, "Lari", 16, Ui.semi, Ui.fg); go.setGravity(Gravity.CENTER); go.setBackground(Ui.round(Ui.a(Ui.fg, 26), 22));
        go.setContentDescription("Lari untuk misi " + m.title); Ui.role(go, "android.widget.Button"); Ui.press(go);
        go.setOnClickListener(v -> {
            if (m.runKm > 0) { pref.edit().putInt("tgKm", m.runKm).apply(); setTarget(m.runKm == 3 ? 1 : m.runKm == 5 ? 2 : m.runKm == 10 ? 3 : CUSTOM); }
            go(0); tryStart();
        });
        r.addView(go, new LinearLayout.LayoutParams(Ui.dp(72), Ui.dp(44)));
    }

    /** Sebut misi yang baru selesai, sekali, tepat setelah lari disimpan. */
    private void earned(long id) {
        List<Db.Run> r = Db.get(this).runs(); int n = r.size(), at = -1; long[] st = new long[n], b = new long[n]; double[] di = new double[n];
        for (int i = 0; i < n; i++) { st[i] = r.get(i).started; di[i] = r.get(i).dist; b[i] = r.get(i).best1; if (r.get(i).id == id) at = i; }
        if (at < 0) return;
        List<String> l = Mission.earned(st, di, b, at, pref.getInt("goal", 15), System.currentTimeMillis());
        if (l.isEmpty()) return;
        LinearLayout q = openSheet(l.size() == 1 ? "Misi selesai" : l.size() + " misi selesai"), g = Ui.col(this); q.addView(g, Ui.lp(-1, -2, 0, 0, 0, 8));
        for (String t : l) row(g, t, null);
        wide(q, "Lihat hasil lari", true, this::closeSheet);
    }

    // ---------- Riwayat ----------
    // Acuan: Nike Run Club https://mobbin.com/screens/990cfe5c-7b29-4608-a26f-6797264cf2fd,
    // daftar per bulan: Nike Training Club https://mobbin.com/screens/d921995e-5680-4b3a-995e-187fea253728

    private int period;                        // 0 minggu, 1 bulan, 2 tahun
    private Calendar from;

    private View history() {
        List<Db.Run> runs = Db.get(this).runs();
        LinearLayout head = Ui.col(this);
        head.setPadding(Ui.dp(20), topIn + Ui.dp(18), Ui.dp(20), 0);
        LinearLayout tr = Ui.row(this);
        tr.addView(title("Riwayat"), Ui.w(1));
        head.addView(tr);
        if (runs.isEmpty()) {
            head.addView(Ui.tv(this, "Belum ada lari. Lari pertamamu akan muncul di sini lengkap dengan garis rutenya.", 17, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 14, 0, 0));
            return head;
        }
        LinearLayout nt = guardData(runs.size(), true);
        if (nt == null) nt = tip("riwayat", "Ada lagi di dalam tiap lari", "Buka salah satu lari untuk melihat grafiknya, memutar ulang rutenya, dan membuat kartu untuk dibagikan.", "Buka lari terakhir", () -> openDetail(runs.get(0).id));
        if (nt != null) head.addView(nt, Ui.lp(-1, -2, 0, 14, 0, 0));
        int k = runs.size();
        long[] st = new long[k], mv = new long[k]; double[] di = new double[k];
        for (int i = 0; i < k; i++) { Db.Run r = runs.get(i); st[i] = r.started; mv[i] = r.moving; di[i] = r.dist; }
        Calendar now = Recap.startOf(System.currentTimeMillis(), period), old = Recap.startOf(st[k - 1], period);
        if (from == null) from = now;
        Recap r = Recap.of(st, di, mv, from, period);
        if (r.runs > 0) tr.addView(tool(R.drawable.ic_share, "Bagikan rekap", Ui.fg, () -> Share.png(this, "rekap-" + Fmt.date(from.getTimeInMillis(), period == 2 ? "yyyy" : period == 1 ? "yyyy-MM" : "yyyy-MM-dd"), Share.recap(r),
                () -> toast("Gagal membuat file. Cek sisa penyimpanan HP.", null, null))), Ui.lp(Ui.dp(48), Ui.dp(48), 0, 0, -12, 0));

        head.addView(seg(new String[]{"Minggu", "Bulan", "Tahun"}, period, x -> { period = x; from = null; go(1); }), Ui.lp(-1, -2, 0, 14, 0, 0));
        LinearLayout nav = Ui.row(this);
        for (int dir : new int[]{-1, 1}) {
            boolean ok = dir < 0 ? from.after(old) : from.before(now);
            ImageView b = Ui.icon(this, dir < 0 ? R.drawable.ic_back : R.drawable.ic_fwd, ok ? Ui.fg : Ui.a(Ui.fg, 60));
            b.setContentDescription(dir < 0 ? "Sebelumnya" : "Berikutnya"); b.setEnabled(ok); Ui.role(b, "android.widget.Button");
            b.setOnClickListener(v -> { from = (Calendar) from.clone(); Recap.shift(from, period, dir); go(1); });
            if (dir > 0) { TextView t = Ui.tv(this, r.title, 17, Ui.semi, Ui.fg); t.setGravity(Gravity.CENTER); nav.addView(t, Ui.w(1)); }
            nav.addView(b, Ui.lp(Ui.dp(48), Ui.dp(48), dir < 0 ? -14 : 0, 0, dir > 0 ? -14 : 0, 0));
        }
        head.addView(nav, Ui.lp(-1, -2, 0, 8, 0, 0));

        LinearLayout d = Ui.row(this); d.setGravity(Gravity.BOTTOM);
        TextView bn = Ui.tv(this, Fmt.km1(r.dist), 76, Ui.semi, Ui.fg); bn.setLetterSpacing(-0.03f); bn.setLineSpacing(0, 1);
        d.addView(bn); d.addView(Ui.tv(this, "km", 24, Ui.med, Ui.dim()), Ui.lp(-2, -2, 8, 0, 0, 13));
        head.addView(d);
        int goal = pref.getInt("goal", 15), sk = Plan.streak(st, di, goal * 1000.0, System.currentTimeMillis());
        if (period == 0) {
            Ui.Bar bar = new Ui.Bar(this); bar.set(r.dist / goal / 1000); head.addView(bar, Ui.lp(-1, Ui.dp(8), 0, 6, 0, 0));
            double left = goal * 1000.0 - r.dist;
            head.addView(Ui.tv(this, (left <= 0 ? "Target " + goal + " km tercapai" : Fmt.km1(left) + " km lagi ke target " + goal + " km") + (sk > 1 && from.equals(now) ? ", " + sk + " minggu berturut-turut" : ""), 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 9, 0, 0));
        } else head.addView(Ui.tv(this, r.prev > 0 ? r.prevTitle + ": " + Fmt.km1(r.prev) + " km" : "Belum ada lari di " + r.prevTitle, 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 2, 0, 0));
        Ui.Bars b = new Ui.Bars(this); b.v = r.bars; b.n = r.labels; b.setContentDescription("Jarak " + r.title + ", " + Fmt.km1(r.dist) + " km");
        head.addView(b, Ui.lp(-1, Ui.dp(150), 0, 10, 0, 0));
        LinearLayout s = Ui.row(this);
        stat(s, "" + r.runs, "Lari", 23); stat(s, r.runs == 0 ? "–" : Fmt.hours(r.moving), "Waktu", 23); stat(s, r.runs == 0 ? "–" : Fmt.pace(r.moving / r.dist), "Pace /km", 23);
        head.addView(s, Ui.lp(-1, -2, 0, 14, 0, 0));
        int[] fl = new int[4];
        Calendar till = (Calendar) from.clone(); Recap.shift(till, period, 1);
        for (Db.Run q : runs) if (q.started >= from.getTimeInMillis() && q.started < till.getTimeInMillis()) fl[q.feel]++;
        if (fl[1] + fl[2] + fl[3] > 0) head.addView(Ui.tv(this, "Rasanya: ringan " + fl[1] + ", sedang " + fl[2] + ", berat " + fl[3], 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 14, 0, 0));
        if (period > 0 && r.pace.size() >= 2) {
            head.addView(sub(period == 2 ? "Pace per bulan" : "Pace tiap lari", "Makin tinggi makin cepat"));
            Ui.Pace p = new Ui.Pace(this); p.v = r.pace; head.addView(p, Ui.lp(-1, Ui.dp(130), 0, 8, 0, 0));
        }

        Db.Run far = null, b1 = null, b5 = null;
        for (Db.Run q : runs) {
            if (far == null || q.dist > far.dist) far = q;
            if (q.best1 > 0 && (b1 == null || q.best1 < b1.best1)) b1 = q;
            if (q.best5 > 0 && (b5 == null || q.best5 < b5.best5)) b5 = q;
        }
        head.addView(sub("Rekor", null));
        LinearLayout rec = Ui.row(this);
        for (Object[] o : new Object[][]{{far, Fmt.km(far.dist), "Terjauh, km"}, {b1, b1 == null ? "–" : Fmt.time(b1.best1), "1 km tercepat"}, {b5, b5 == null ? "–" : Fmt.time(b5.best5), "5 km tercepat"}}) {
            View c = (View) stat(rec, (String) o[1], (String) o[2], 23).getParent();
            Db.Run q = (Db.Run) o[0];
            if (q != null) { c.setMinimumHeight(Ui.dp(48)); c.setOnClickListener(v -> openDetail(q.id)); Ui.role(c, "android.widget.Button"); }
        }
        head.addView(rec, Ui.lp(-1, -2, 0, 12, 0, 0));
        long t5 = Predict.at(st, di, mv, 5000, System.currentTimeMillis()), t10 = Predict.at(st, di, mv, 10000, System.currentTimeMillis());
        LinearLayout pr = Ui.col(this);
        link(pr, "Perkiraan waktu lomba", t5 < 0 ? "Perlu satu lari minimal 1,5 km dalam 6 minggu ini" : "5 km " + Fmt.time(t5) + ", 10 km " + Fmt.time(t10), () -> predictSheet(st, di, mv, 0));
        head.addView(pr, Ui.lp(-1, -2, 0, 14, 0, 0));

        List<Object> items = new ArrayList<>(); String mon = "";
        for (Db.Run q : runs) { String m = Fmt.date(q.started, "MMMM yyyy"); if (!m.equals(mon)) { items.add(m); mon = m; } items.add(q); }
        Map<String, Double> sums = new HashMap<>();
        for (Db.Run q : runs) sums.merge(Fmt.date(q.started, "MMMM yyyy"), q.dist, Double::sum);
        ListView lv = new ListView(this);
        lv.setDivider(null); lv.setSelector(new ColorDrawable(0)); lv.setVerticalScrollBarEnabled(false);
        lv.addHeaderView(head, null, false);
        lv.setClipToPadding(false); lv.setPadding(0, 0, 0, Ui.dp(70) + botIn);
        lv.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup g) {
                Object o = items.get(i);
                if (o instanceof Db.Run) return item((Db.Run) o, i + 1 < items.size() && items.get(i + 1) instanceof Db.Run);
                LinearLayout h = Ui.row(MainActivity.this); h.setPadding(Ui.dp(20), Ui.dp(26), Ui.dp(20), Ui.dp(6)); h.setGravity(Gravity.BOTTOM);
                h.addView(Ui.tv(MainActivity.this, (String) o, 20, Ui.semi, Ui.fg), Ui.w(1));
                h.addView(Ui.tv(MainActivity.this, Fmt.km1(sums.get(o)) + " km", 16, Ui.reg, Ui.dim()));
                return h;
            }
        });
        return lidded(lv);
    }

    private View sub(String t, String note) {
        LinearLayout c = Ui.col(this); c.setPadding(0, Ui.dp(28), 0, 0);
        TextView v = Ui.tv(this, t, 20, Ui.semi, Ui.fg); v.setAccessibilityHeading(true); c.addView(v);
        if (note != null) c.addView(Ui.tv(this, note, 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 3, 0, 0));
        return c;
    }

    private View item(Db.Run r, boolean line) {
        LinearLayout w = Ui.col(this); w.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        LinearLayout l = Ui.row(this); l.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
        Track t = new Track(this); t.thumb = r.thumb;
        l.addView(t, Ui.lp(Ui.dp(60), Ui.dp(60), -8, 0, 0, 0));
        LinearLayout m = Ui.col(this);
        m.addView(Ui.tv(this, Fmt.km(r.dist) + " km", 21, Ui.semi, Ui.fg));
        m.addView(Ui.tv(this, Fmt.date(r.started, "EEEE, d MMM, HH.mm"), 15, Ui.reg, Ui.dim()), Ui.lp(-2, -2, 0, 3, 0, 0));
        LinearLayout.LayoutParams mp = Ui.w(1); mp.leftMargin = Ui.dp(8); l.addView(m, mp);
        LinearLayout e = Ui.col(this); e.setGravity(Gravity.END);
        e.addView(Ui.tv(this, Fmt.time(r.moving), 16, Ui.med, Ui.fg));
        e.addView(Ui.tv(this, Fmt.pace(r.moving / r.dist) + " /km", 15, Ui.reg, Ui.dim()), Ui.lp(-2, -2, 0, 5, 0, 0));
        l.addView(e);
        l.setOnClickListener(v -> openDetail(r.id)); Ui.role(l, "android.widget.Button");
        w.addView(l);
        if (line) { View s = new View(this); s.setBackgroundColor(Ui.line()); w.addView(s, new LinearLayout.LayoutParams(-1, 1)); }
        return w;
    }

    private void predictSheet(long[] st, double[] di, long[] mv, int which) {
        LinearLayout l = openSheet("Perkiraan waktu lomba");
        LinearLayout box = Ui.col(this);
        double[] goals = {5000, 10000, 21097.5};
        java.util.function.IntConsumer paint = k -> {
            box.removeAllViews();
            long t = Predict.at(st, di, mv, goals[k], System.currentTimeMillis());
            box.addView(Ui.tv(this, t < 0 ? "–" : Fmt.time(t), 60, Ui.semi, Ui.fg));
            if (t > 0) box.addView(Ui.tv(this, "Pace " + Fmt.pace(t / goals[k]) + " /km", 17, Ui.med, Ui.dim()), Ui.lp(-1, -2, 0, 2, 0, 0));
            List<Double> tr = Predict.trend(st, di, mv, goals[k], 24);
            if (tr.size() >= 2) {
                box.addView(sub("Perkembangan", "Perkiraan setelah tiap lari. Makin tinggi makin cepat"));
                Ui.Pace p = new Ui.Pace(this); p.time = true; p.v = tr; box.addView(p, Ui.lp(-1, Ui.dp(150), 0, 10, 0, 0));
            }
            box.addView(Ui.tv(this, "Dihitung dari lari terbaikmu dalam 6 minggu terakhir, minimal 1,5 km. Untuk jarak yang jauh lebih panjang dari latihanmu, hasil aslinya biasanya lebih lambat.", 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 16, 0, 0));
        };
        l.addView(seg(new String[]{"5 km", "10 km", "21,1 km"}, which, paint));
        l.addView(box, Ui.lp(-1, -2, 0, 16, 0, 0));
        paint.accept(which);
    }

    // ---------- Detail ----------
    // Acuan: Runna https://mobbin.com/screens/4018aae9-3bc9-43ec-b63a-e24b66defe16, tabel per km: AllTrails https://mobbin.com/screens/a39b80cf-cc55-426d-a225-f0dc9cd3740b

    private void openDetail(long id) {
        Db.Run r = Db.get(this).run(id);
        if (r == null || detail != null) return;
        tipDone("riwayat");
        List<RunEngine.Pt> pts = Db.get(this).points(id);
        RunEngine e = new RunEngine(); e.restore(pts, r.moving);

        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Ui.bg); f.setClickable(true);
        LinearLayout pg = Ui.col(this);
        FrameLayout mf = new FrameLayout(this);
        MapView map = new MapView(this); map.still = true; map.pts = pts; map.padTop = topIn; map.padBottom = Ui.dp(64); map.fit(pts); map.setContentDescription("Peta rute, ketuk untuk memperbesar");
        map.setOnClickListener(v -> bigMap(pts));
        mf.addView(map, new FrameLayout.LayoutParams(-1, -1));
        TextView cr = Ui.tv(this, MapStore.CREDIT, 11, Ui.reg, Ui.a(Ui.fg, 200)); cr.setShadowLayer(3, 0, 0, Ui.bg);
        FrameLayout.LayoutParams crp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM); crp.setMargins(Ui.dp(20), 0, 0, Ui.dp(8)); mf.addView(cr, crp);
        if (pts.size() > 1 && r.dist > 100) {
            TextView re = Ui.button(this, "Putar ulang rute", Ui.over(), Ui.fg, 48); re.setTextSize(15); re.setPadding(Ui.dp(18), 0, Ui.dp(18), 0); re.setOnClickListener(v -> { if (fly == null) fly = new FlyUi(this, r, pts); });
            FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, Ui.dp(48), Gravity.BOTTOM | Gravity.END); rp.setMargins(0, 0, Ui.dp(16), Ui.dp(34)); mf.addView(re, rp);
        }
        pg.addView(mf, new LinearLayout.LayoutParams(-1, topIn + Ui.dp(pts.isEmpty() ? 60 : 330)));
        if (pts.isEmpty()) mf.removeAllViews();
        LinearLayout l = Ui.col(this); l.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(20), 0); pg.addView(l);

        l.addView(Ui.tv(this, Fmt.date(r.started, "EEEE, d MMMM yyyy, HH.mm"), 16, Ui.reg, Ui.dim()));
        LinearLayout d = Ui.row(this); d.setGravity(Gravity.BOTTOM);
        TextView bn = Ui.tv(this, Fmt.km(r.dist), 76, Ui.semi, Ui.fg); bn.setLetterSpacing(-0.03f); bn.setLineSpacing(0, 1);
        d.addView(bn); d.addView(Ui.tv(this, "km", 24, Ui.med, Ui.dim()), Ui.lp(-2, -2, 8, 0, 0, 13));
        l.addView(d);

        // Selisih antara jarak tersimpan dan panjang garis GPS = bagian yang dihitung dari langkah.
        double line = 0; for (int i = 1; i < pts.size(); i++) if (!pts.get(i).est && pts.get(i).seg == pts.get(i - 1).seg) line += pts.get(i).d - pts.get(i - 1).d;
        if (r.dist - line > 30) l.addView(Ui.tv(this, (line < 1 ? "Semua jaraknya" : Fmt.km(r.dist - line) + " km") + " perkiraan dari langkah, karena GPS tidak dapat sinyal" + (pts.stream().anyMatch(q -> q.est) ? ". Garis putus-putus di peta adalah posisi perkiraannya." : ""), 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 2, 0, 0));
        List<String[]> v = new ArrayList<>();
        v.add(new String[]{Fmt.time(r.moving), "Waktu"}); v.add(new String[]{Fmt.pace(r.moving / r.dist), "Pace /km"});
        v.add(new String[]{"" + Math.round(pref.getInt("kg", 60) * r.dist / 1000 * 1.036), "Kalori, perkiraan"});
        if (r.best1 > 0) v.add(new String[]{Fmt.time(r.best1), "1 km tercepat"});
        if (r.best5 > 0) v.add(new String[]{Fmt.time(r.best5), "5 km tercepat"});
        if (r.spm > 0) v.add(new String[]{"" + r.spm, "Langkah per menit"});
        if (r.batt1 >= 0) v.add(new String[]{Math.max(0, r.batt0 - r.batt1) + "%", "Baterai terpakai"});
        for (int i = 0; i < v.size(); i += 3) {
            LinearLayout s = Ui.row(this); s.setGravity(Gravity.TOP);
            for (int j = i; j < i + 3; j++) if (j < v.size()) stat(s, v.get(j)[0], v.get(j)[1], 23); else s.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            l.addView(s, Ui.lp(-1, -2, 0, i == 0 ? 10 : 18, 0, 0));
        }

        if (!e.kmMarks.isEmpty()) {
            l.addView(sub("Pace per km", null), Ui.lp(-1, -2, 0, 0, 0, 12));
            double fast = 1e9;
            for (int i = 0; i < e.kmMarks.size(); i++) fast = Math.min(fast, e.splitSec(i));
            for (int i = 0; i < e.kmMarks.size(); i++) split(l, "" + (i + 1), e.splitSec(i), fast, i > 0);
            double rest = r.dist - e.kmMarks.size() * 1000.0;
            if (rest >= 100) split(l, Fmt.km(rest), (r.moving - e.kmMarks.get(e.kmMarks.size() - 1)) / rest, fast, true);
        }

        if (pref.getBoolean("tinggi", true) && Climb.walk(pts) != null) {
            FrameLayout hb = new FrameLayout(this); hb.setMinimumHeight(Ui.dp(292)); l.addView(hb, new LinearLayout.LayoutParams(-1, -2)); hill(hb, pts, r.dist, false); // ruangnya dipesan dulu supaya isi di bawahnya tidak bergeser
        }

        double[] sg = Route.parse(r.sig);
        List<Db.Run> same = new ArrayList<>();
        if (sg != null) for (Db.Run q : Db.get(this).runs()) if (q.id != id && Route.same(sg, r.dist, Route.parse(q.sig), q.dist)) same.add(q);
        if (!same.isEmpty()) {
            // Panjang GPS sedikit berbeda tiap lari, jadi yang dibandingkan pace, bukan waktu.
            List<Db.Run> all = new ArrayList<>(same); all.add(r); all.sort(Comparator.comparingDouble((Db.Run q) -> q.moving / q.dist));
            int rank = all.indexOf(r) + 1; Db.Run top = all.get(rank == 1 ? 1 : 0);
            double gap = Math.abs(top.moving / top.dist - r.moving / r.dist);
            String gt = gap < 59.5 ? Math.round(gap) + " detik per km" : Fmt.pace(gap) + " per km";
            l.addView(sub("Rute yang sama", all.size() + " kali lari di sini. " + (rank == 1 ? "Ini yang tercepat, " + gt + " di depan " + Fmt.date(top.started, "d MMM") + "." : "Ini urutan " + rank + ", " + gt + " di belakang " + Fmt.date(top.started, "d MMM") + ".")));
            LinearLayout g = Ui.col(this);
            for (int i = 0; i < Math.min(5, all.size()); i++) {
                Db.Run q = all.get(i);
                LinearLayout x = row(g, Fmt.pace(q.moving / q.dist) + " /km", Ui.tv(this, Fmt.date(q.started, "d MMMM yyyy") + (q.id == id ? ", lari ini" : ""), 15, Ui.reg, Ui.dim()));
                x.addView(Ui.tv(this, Fmt.time(q.moving), 17, Ui.med, Ui.fg));
                if (q.id != id) { x.setOnClickListener(y -> { View o = detail; detail = null; openDetail(q.id); h.postDelayed(() -> root.removeView(o), 340); }); Ui.role(x, "android.widget.Button"); }
            }
            l.addView(g, Ui.lp(-1, -2, 0, 4, 0, 0));
        }

        LinearLayout nt = Ui.col(this);
        TextView fs = Ui.tv(this, "", 15, Ui.reg, Ui.dim()), ss = Ui.tv(this, "", 15, Ui.reg, Ui.dim());
        Runnable show = () -> {
            fs.setText(r.feel == 0 && r.note.isEmpty() ? "Tulis rasanya lari ini" : (r.feel == 0 ? "" : FEEL[r.feel]) + (r.feel > 0 && !r.note.isEmpty() ? ". " : "") + r.note);
            String nm = "Belum dipilih";
            for (Db.Shoe s : Db.get(this).shoes()) if (s.id == r.shoe) nm = s.name;
            ss.setText(nm);
        };
        show.run();
        LinearLayout nr = row(nt, "Catatan", fs); nr.addView(Ui.icon(this, R.drawable.ic_fwd, Ui.dim())); Ui.role(nr, "android.widget.Button");
        nr.setOnClickListener(x -> noteSheet(r, show));
        if (!Db.get(this).shoes().isEmpty()) {
            LinearLayout sr = row(nt, "Sepatu", ss); sr.addView(Ui.icon(this, R.drawable.ic_fwd, Ui.dim())); Ui.role(sr, "android.widget.Button");
            sr.setOnClickListener(x -> {
                LinearLayout q = openSheet("Sepatu untuk lari ini");
                for (Db.Shoe s : Db.get(this).shoes()) wide(q, s.name, s.id == r.shoe, () -> { r.shoe = s.id; Db.get(this).extra(r.id, r.feel, r.note, r.shoe); show.run(); closeSheet(); });
            });
        }
        if (pts.size() > 1) link(nt, "Simpan rute ini", "Supaya bisa diikuti lagi lain kali", () -> {
            List<Double> o = new ArrayList<>(); double step = Math.max(20, r.dist / 400), at = -1e9;
            for (int i = 0; i < pts.size(); i++) { RunEngine.Pt p = pts.get(i); if (p.d - at >= step || i == pts.size() - 1) { o.add(p.lat); o.add(p.lon); at = p.d; } }
            double[] ll = new double[o.size()]; for (int i = 0; i < ll.length; i++) ll[i] = o.get(i);
            saveWay(ll, r.dist, "", null);
        });
        l.addView(nt, Ui.lp(-1, -2, 0, 20, 0, 0));
        TextView del = Ui.tv(this, "Hapus lari ini", 17, Ui.med, Ui.dim());
        del.setGravity(Gravity.CENTER_VERTICAL); Ui.role(del, "android.widget.Button");
        del.setOnClickListener(x -> {
            Db.get(this).deleted(id, true); closeDetail();
            toast("Lari dihapus", "Urungkan", () -> { Db.get(this).deleted(id, false); go(tab); });
        });
        View ln = new View(this); ln.setBackgroundColor(Ui.line()); l.addView(ln, new LinearLayout.LayoutParams(-1, 1));
        l.addView(del, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        ScrollView sc = new ScrollView(this); sc.setVerticalScrollBarEnabled(false); sc.setClipToPadding(false);
        sc.setPadding(0, 0, 0, Ui.dp(92) + botIn); sc.addView(pg);
        f.addView(sc, new FrameLayout.LayoutParams(-1, -1));
        f.addView(lid(), new FrameLayout.LayoutParams(-1, topIn));
        View lid = new View(this); lid.setBackgroundColor(Ui.bg); lid.setVisibility(View.GONE); f.addView(lid, new FrameLayout.LayoutParams(-1, topIn + Ui.dp(68)));
        sc.setOnScrollChangeListener((x, a, y, c, o) -> lid.setVisibility(y > Ui.dp(pts.isEmpty() ? 0 : 262) ? View.VISIBLE : View.GONE));
        ImageView back = tool(R.drawable.ic_back, "Kembali", Ui.fg, this::closeDetail); back.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52)); bp.setMargins(Ui.dp(16), topIn + Ui.dp(8), 0, 0); f.addView(back, bp);

        FrameLayout foot = new FrameLayout(this); foot.setBackgroundColor(Ui.bg);
        foot.setPadding(Ui.dp(20), Ui.dp(10), Ui.dp(20), botIn + Ui.dp(14));
        TextView sh = Ui.button(this, "Bagikan", Ui.AC, Ui.INK, 58); sh.setTextSize(18);
        sh.setOnClickListener(x -> { if (share == null) share = new ShareUi(this, r, pts); });
        foot.addView(sh, new FrameLayout.LayoutParams(-1, Ui.dp(58)));
        f.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        showOver(f);
    }

    private View bigMap;

    private void bigMap(List<RunEngine.Pt> pts) {
        FrameLayout f = new FrameLayout(this); f.setClickable(true);
        MapView m = new MapView(this); m.pts = pts; m.padTop = topIn; m.padBottom = botIn; m.fit(pts); f.addView(m, new FrameLayout.LayoutParams(-1, -1));
        ImageView back = tool(R.drawable.ic_back, "Tutup peta", Ui.fg, this::onBackPressed); back.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52)); bp.setMargins(Ui.dp(16), topIn + Ui.dp(8), 0, 0); f.addView(back, bp);
        MapStore ms = MapStore.get(this);
        TextView get = pill(""); get.setTextColor(Ui.bg); get.setBackground(Ui.round(Ui.fg, 22)); get.setVisibility(View.GONE);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-2, Ui.dp(44), Gravity.TOP | Gravity.END); gp.setMargins(0, topIn + Ui.dp(12), Ui.dp(16), 0); f.addView(get, gp);
        builderMap = () -> {
            List<Long> need = m.missing(); int left = ms.left;
            get.setVisibility(left > 0 || !need.isEmpty() && ms.link() > 0 ? View.VISIBLE : View.GONE);
            get.setText(left > 0 ? "Mengunduh peta, sisa " + left : "Unduh peta di layar ini, " + mb(need));
        };
        get.setOnClickListener(v -> { if (ms.left == 0) { ms.fetch(m.missing()); builderMap.run(); } });
        m.moved = () -> { if (builderMap != null) builderMap.run(); };
        h.postDelayed(m.moved, 300);
        TextView cr = Ui.tv(this, MapStore.CREDIT, 11, Ui.reg, Ui.a(Ui.fg, 200)); cr.setShadowLayer(3, 0, 0, Ui.bg);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM); cp.setMargins(Ui.dp(20), 0, 0, botIn + Ui.dp(10)); f.addView(cr, cp);
        bigMap = f;
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
        if (ValueAnimator.areAnimatorsEnabled()) { f.setAlpha(0); f.animate().alpha(1).setDuration(200); }
    }

    private static final String[] FEEL = {"", "Ringan", "Sedang", "Berat"};

    EditText input(String hint, String val, int max) {
        EditText e = new EditText(this);
        e.setText(val); e.setHint(hint); e.setTextSize(17); e.setTypeface(Ui.reg); e.setTextColor(Ui.fg); e.setHintTextColor(Ui.a(Ui.fg, 140));
        e.setBackground(Ui.round(Ui.a(Ui.fg, 22), 14)); e.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return e;
    }

    private void noteSheet(Db.Run r, Runnable then) {
        LinearLayout l = openSheet("Bagaimana rasanya?");
        LinearLayout s = Ui.row(this);
        s.setBackground(Ui.round(Ui.a(Ui.fg, 22), 14)); s.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        int[] pick = {r.feel};
        TextView[] t = new TextView[3];
        Runnable paint = () -> { for (int i = 0; i < 3; i++) {
            boolean on = pick[0] == i + 1;
            t[i].setBackground(on ? Ui.round(Ui.fg, 11) : null); t[i].setTextColor(on ? Ui.bg : Ui.fg); t[i].setSelected(on);
        } };
        for (int i = 0; i < 3; i++) {
            int k = i + 1;
            t[i] = Ui.tv(this, FEEL[k], 16, Ui.med, Ui.fg); t[i].setGravity(Gravity.CENTER); Ui.role(t[i], "android.widget.RadioButton");
            t[i].setOnClickListener(v -> { pick[0] = pick[0] == k ? 0 : k; paint.run(); });
            s.addView(t[i], new LinearLayout.LayoutParams(0, Ui.dp(44), 1));
        }
        paint.run();
        l.addView(s);
        EditText e = input("Catatan singkat, boleh kosong", r.note, 200);
        l.addView(e, Ui.lp(-1, -2, 0, 12, 0, 4));
        wide(l, "Simpan", true, () -> { r.feel = pick[0]; r.note = e.getText().toString().trim(); Db.get(this).extra(r.id, r.feel, r.note, r.shoe); then.run(); closeSheet(); });
    }

    private void shoeWarn(long run) {
        Db.Run r = Db.get(this).run(run);
        if (r == null || r.shoe == 0) return;
        for (Db.Shoe s : Db.get(this).shoes())
            if (s.id == r.shoe && s.total() >= s.limit * 1000.0) toast(s.name + " sudah " + Math.round(s.total() / 1000) + " km. Waktunya ganti sepatu.", null, null);
    }

    private void shoeSheet(Db.Shoe s) {
        boolean fresh = s.id == 0;
        LinearLayout l = openSheet(fresh ? "Tambah sepatu" : s.name);
        EditText e = input("Nama sepatu", s.name == null ? "" : s.name, 40);
        l.addView(e, Ui.lp(-1, -2, 0, 0, 0, 6));
        LinearLayout g = Ui.col(this); l.addView(g);
        pref.edit().putInt("tmpBase", (int) Math.round(s.base / 1000)).putInt("tmpLimit", s.limit).apply();
        stepper(g, fresh ? "Sudah dipakai" : "Pemakaian awal", "tmpBase", 0, 0, 2000, 10, x -> x + " km", null);
        stepper(g, "Ingatkan di", "tmpLimit", 500, 100, 2000, 50, x -> x + " km", null);
        java.util.function.Consumer<Boolean> save = use -> {
            String n = e.getText().toString().trim();
            if (n.isEmpty()) { e.setHint("Isi nama sepatu dulu"); e.requestFocus(); return; }
            s.name = n; s.base = pref.getInt("tmpBase", 0) * 1000.0; s.limit = pref.getInt("tmpLimit", 500);
            if (use) s.retired = false;
            long id = Db.get(this).saveShoe(s);
            if (use) pref.edit().putLong("shoe", id).apply();
            closeSheet(); go(tab);
        };
        boolean cur = !fresh && pref.getLong("shoe", 0) == s.id;
        wide(l, fresh ? "Simpan dan pakai" : cur ? "Simpan" : "Pakai untuk lari berikutnya", true, () -> save.accept(!cur));
        if (!fresh && !s.retired) wide(l, "Pensiunkan", false, () -> {
            s.retired = true; Db.get(this).saveShoe(s);
            if (cur) pref.edit().putLong("shoe", 0).apply();
            closeSheet(); go(tab);
        });
    }

    private void split(LinearLayout c, String n, double sec, double fast, boolean gap) {
        LinearLayout r = Ui.row(this);
        r.addView(Ui.tv(this, n, 16, Ui.med, Ui.dim()), new LinearLayout.LayoutParams(Ui.dp(44), -2));
        Ui.Bar b = new Ui.Bar(this); b.set(fast / sec);
        r.addView(b, new LinearLayout.LayoutParams(0, Ui.dp(8), 1));
        TextView v = Ui.tv(this, Fmt.pace(sec), 17, Ui.semi, Ui.fg); v.setGravity(Gravity.END);
        r.addView(v, new LinearLayout.LayoutParams(Ui.dp(62), -2));
        c.addView(r, Ui.lp(-1, -2, 0, gap ? 14 : 0, 0, 0));
    }

    /** Tanjakan, turunan, dan penampang ketinggian. Petaknya kecil dan diunduh sekali, mengikuti aturan unduh peta. */
    private void hill(FrameLayout box, List<RunEngine.Pt> pts, double dist, boolean ask) {
        Dem dem = new Dem(this); LinearLayout c = Ui.col(this); box.removeAllViews(); box.addView(c, new FrameLayout.LayoutParams(-1, -2));
        c.addView(sub("Ketinggian", null));
        TextView st = Ui.tv(this, "Menghitung ketinggian", 16, Ui.reg, Ui.dim()); c.addView(st, Ui.lp(-1, -2, 0, 6, 0, 0));
        MapStore m = MapStore.get(this); boolean may = ask || m.auto();
        netPool.execute(() -> {
            Climb k = null; int need = 0; boolean fail = false;
            try {
                List<Long> want = dem.missing(Climb.walk(pts)); need = want.size();
                if (need > 0 && may) { dem.load(want); need = 0; }
                if (need == 0) k = dem.climb(pts);
            } catch (java.io.IOException | RuntimeException e) { android.util.Log.w("jejak", "ketinggian: " + e); fail = true; }
            Climb got = k; int left = need; boolean bad = fail;
            h.post(() -> {
                if (isDestroyed() || !box.isAttachedToWindow() && detail == null) return;
                if (got == null) {
                    st.setText(bad || left == 0 || m.link() == 0 ? "Data ketinggian belum bisa diunduh. Butuh internet sekali saja." : "Butuh data sekitar " + left * 35 + " KB, sekali unduh untuk daerah ini.");
                    TextView go = Ui.button(this, bad || m.link() == 0 ? "Coba lagi" : "Unduh", Ui.a(Ui.fg, 26), Ui.fg, 48); go.setTextSize(16); go.setOnClickListener(v -> hill(box, pts, dist, true));
                    c.addView(go, Ui.lp(-1, Ui.dp(48), 0, 14, 0, 0)); box.setMinimumHeight(0); return;
                }
                c.removeView(st);
                LinearLayout s = Ui.row(this); s.setGravity(Gravity.TOP);
                stat(s, Math.round(got.up) + " m", "Naik", 23); stat(s, Math.round(got.down) + " m", "Turun", 23); stat(s, Math.round(got.high) + " m", "Titik tertinggi", 23);
                c.addView(s, Ui.lp(-1, -2, 0, 10, 0, 0));
                Ui.Hill g = new Ui.Hill(this); g.k = got; g.len = dist;
                g.setContentDescription("Grafik ketinggian dari " + Math.round(got.low) + " sampai " + Math.round(got.high) + " meter"); c.addView(g, Ui.lp(-1, Ui.dp(130), 0, 14, 0, 0));
                c.addView(Ui.tv(this, "Perkiraan dari peta ketinggian. Jembatan dan gundukan kecil tidak terbaca.", 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 8, 0, 0));
            });
        });
    }

    private void closeDetail() {
        if (detail == null) return;
        View v = detail; detail = null; pane = null; leave = null; builderMap = null;
        go(tab);
        if (!ValueAnimator.areAnimatorsEnabled()) { root.removeView(v); return; }
        v.animate().translationX(root.getWidth()).setDuration(170).setInterpolator(Ui.IN).withEndAction(() -> root.removeView(v));
    }

    // ---------- Sheet ----------

    ShareUi share; FlyUi fly;

    private void message(String title, String text, String yes, Runnable onYes, String no, Runnable onNo) {
        LinearLayout l = openSheet(title);
        l.addView(Ui.tv(this, text, 17, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 20));
        TextView y = Ui.button(this, yes, Ui.AC, Ui.INK, 56);
        y.setOnClickListener(v -> { closeSheet(); onYes.run(); });
        l.addView(y, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        TextView n = Ui.button(this, no == null ? "Nanti" : no, Ui.a(Ui.fg, 30), Ui.fg, 56);
        n.setOnClickListener(v -> { closeSheet(); if (onNo != null) onNo.run(); });
        l.addView(n, Ui.lp(-1, Ui.dp(56), 0, 10, 0, 0));
        // Pertanyaan yang butuh jawaban tidak boleh hilang karena ketukan di luar.
        if (no != null) { sheet.setOnClickListener(v -> { }); sheetBack = onNo; }
    }

    LinearLayout openSheet(String title) {
        if (sheet != null) root.removeView(sheet);
        sheetBack = null; readyGps = null;
        sheet = new FrameLayout(this);
        sheet.setBackgroundColor(Ui.a(0, 165));
        sheet.setOnClickListener(v -> closeSheet());
        LinearLayout box = Ui.col(this);
        box.setBackground(top(Ui.bg)); box.setClickable(true); box.setPadding(0, Ui.dp(22), 0, 0);
        TextView hd = one(Ui.tv(this, title, 24, Ui.semi, Ui.fg)); hd.setAccessibilityHeading(true); box.addView(hd, Ui.lp(-1, -2, 20, 0, 20, 14));
        LinearLayout l = Ui.col(this); l.setPadding(Ui.dp(20), 0, Ui.dp(20), botIn + Ui.dp(18));
        // Isi panjang digulir di dalam sheet, tidak pernah melewati atas layar.
        ScrollView sc = new ScrollView(this) {
            @Override protected void onMeasure(int w, int x) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(x), Math.round(MainActivity.this.root.getHeight() * 0.86f) - MainActivity.this.root.getPaddingBottom() - Ui.dp(64)), MeasureSpec.AT_MOST)); }
        };
        sc.setVerticalScrollBarEnabled(false); sc.addView(l); box.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        sheet.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        if (ValueAnimator.areAnimatorsEnabled()) {
            sheet.setAlpha(0); sheet.animate().alpha(1).setDuration(200);
            box.setTranslationY(Ui.dp(320)); box.animate().translationY(0).setDuration(300).setInterpolator(Ui.OUT);
        }
        return l;
    }

    private Drawable top(int color) {
        GradientDrawable g = new GradientDrawable(); float r = Ui.dp(28);
        g.setColor(color); g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    void closeSheet() {
        if (sheet == null) return;
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        FrameLayout s = sheet; sheet = null; sheetBack = null; readyGps = null;
        if (!ValueAnimator.areAnimatorsEnabled()) { root.removeView(s); return; }
        s.getChildAt(0).animate().translationY(s.getChildAt(0).getHeight()).setDuration(150).setInterpolator(Ui.IN);
        s.animate().alpha(0).setDuration(150).withEndAction(() -> root.removeView(s));
    }

    // ---------- Setelan ----------
    // Acuan: Garmin Connect https://mobbin.com/screens/6701f8e5-4139-47ca-8ec0-7088229f287d (daftar datar, nilai sekarang di bawah nama)

    private String pane;
    private FrameLayout paneView;

    private View settings() {
        LinearLayout l = body();
        l.addView(title("Setelan"));
        LinearLayout safe = guardData(Db.get(this).runs().size(), false); if (safe != null) l.addView(safe, Ui.lp(-1, -2, 0, 14, 0, 0));
        l.addView(Ui.tv(this, "Tampilan", 17, Ui.med, Ui.fg), Ui.lp(-1, -2, 0, 20, 0, 0));
        l.addView(seg(new String[]{"Ikut HP", "Terang", "Gelap"}, pref.getInt("theme", 0), x -> {
            pref.edit().putInt("theme", x).apply(); go(3);
            getSystemService(UiModeManager.class).setApplicationNightMode(x == 1 ? UiModeManager.MODE_NIGHT_NO : x == 2 ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_AUTO);
        }), Ui.lp(-1, -2, 0, 10, 0, 0));
        LinearLayout g = Ui.col(this);
        l.addView(g, Ui.lp(-1, -2, 0, 12, 0, 0));
        Db.Shoe sh = null; for (Db.Shoe s : Db.get(this).shoes()) if (s.id == pref.getLong("shoe", 0)) sh = s;
        int done = pref.getInt("planDone", 0);
        String[][] n = {
                {"Suara dan pencatatan", pref.getBoolean("voice", true) ? "Suara tiap 1 km nyala" : "Suara tiap 1 km mati"},
                {"Musik", pref.getBoolean("rhythm", true) ? "Ikut ritme lari" : "Urutan biasa"},
                {"Peta", Fmt.km1(MapStore.get(this).size() * 100 / 1048576.0 * 10) + " MB terpakai"},
                {"Latihan 5 km", !pref.getBoolean("planOn", false) ? "Mati" : done >= Plan.TOTAL ? "Selesai" : "Minggu " + Plan.week(done) + " dari " + Plan.WEEKS},
                {"Sepatu", sh == null ? "Belum ada" : sh.name + ", " + Fmt.km1(sh.total()) + " km"},
                {"Target dan badan", pref.getInt("goal", 15) + " km per minggu, " + pref.getInt("kg", 60) + " kg"},
                {"Island dan widget", Settings.canDrawOverlays(this) && pref.getBoolean("island", true) ? "Island di bawah notch" : "Notifikasi biasa"},
                {"Kontak darurat", pref.getString("sosNum", "").isEmpty() ? "Belum diisi" : pref.getString("sosName", "")}};
        String acc = Drive.account(this);
        link(g, "Akun dan cadangan", acc == null ? "Belum masuk" : driveLine(), () -> openPane("Akun dan cadangan"));
        Update.Rel up = Update.known(this);
        if (up != null) link(g, "Miletape " + up.name + " tersedia", "Ketuk untuk memperbarui, " + Update.mb(up), this::updateSheet);
        for (String[] s : n) link(g, s[0], s[1], () -> openPane(s[0]));
        link(g, ALL, "Lihat apa saja yang bisa dilakukan Miletape", () -> openPane(ALL));
        link(g, "Lihat panduan", "Kenalan lagi dengan tombol utama", () -> { if (RunService.live != null) toast("Selesaikan larimu dulu", null, null); else tourStart(0); });
        if (up == null) link(g, "Versi aplikasi", Update.mine(this), this::updateSheet);
        l.addView(Ui.tv(this, "Riwayat lari tersimpan di HP ini, dan di Google Drive-mu kalau kamu masuk. Internet juga dipakai untuk peta detail, lagu, dan cek versi baru.", 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 16, 0, 0));
        return scroll(l, 58);
    }

    private void openPane(String k) {
        if (detail != null) return;
        paneView = new FrameLayout(this); paneView.setBackgroundColor(Ui.bg); paneView.setClickable(true);
        pane = k;
        fillPane();
        showOver(paneView);
    }

    private void fillPane() {
        int keep = paneView.getChildCount() > 0 ? ((ScrollView) paneView.getChildAt(0)).getScrollY() : 0;
        paneView.removeAllViews();
        LinearLayout l = Ui.col(this);
        l.setPadding(Ui.dp(20), topIn + Ui.dp(4), Ui.dp(20), Ui.dp(20));
        l.addView(backRow(), new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        TextView t = title(pane); t.setTextSize(30); l.addView(t, Ui.lp(-1, -2, 0, 4, 0, 10));
        LinearLayout g = Ui.col(this); l.addView(g);
        String note = null;
        switch (pane) {
            case "Suara dan pencatatan": {
                toggle(g, "Suara tiap 1 km", "Menyebut jarak, waktu, dan pace", "voice", null);
                TextView voice = Ui.tv(this, "Pastikan terdengar sebelum lari", 15, Ui.reg, Ui.dim());
                LinearLayout tr = row(g, "Coba suara", voice);
                tr.setOnClickListener(v -> tryVoice(voice)); Ui.role(tr, "android.widget.Button");
                tr.addView(Ui.tv(this, "Putar", 16, Ui.semi, Ui.fg));
                toggle(g, "Hitung mundur 3 detik", "Sempat memasukkan HP ke saku", "count", null);
                toggle(g, "Ajakan putar balik", "Di separuh target jarak", "half", null);
                toggle(g, "Jeda otomatis", "Waktu berhenti saat kamu diam 8 detik", "auto", null);
                break;
            }
            case "Musik": {
                toggle(g, "Musik otomatis", "Lagu di HP menyala saat lari mulai", "autoplay", null);
                toggle(g, "Mulai dari Favorit online", "Pakai lagu Favorit di Koleksi, bukan lagu di HP", "autoOnline", false, null);
                toggle(g, "Ikut ritme lari", "Lagu berikutnya dipilih yang temponya dekat dengan langkahmu", "rhythm", null);
                toggle(g, "Radio otomatis", "Antrean online disambung lagu serupa", "ytAuto", null);
                toggle(g, "Rekomendasi ikut kebiasaan", "Dari lagu yang sering kamu putar atau lewati", "ytTaste", null);
                java.util.function.Consumer<Boolean> re = x -> { if (MusicService.live != null) MusicService.live.words(); MusicWidget.paint(this); };
                toggle(g, "Lirik di notifikasi", "Baris yang dinyanyikan menggantikan judul lagu", "noteLyric", false, () -> re.accept(true));
                toggle(g, "Lirik dalam huruf Latin", "Untuk lagu Korea, Jepang, dan Mandarin", "ytLatin", () -> re.accept(true));
                toggle(g, "Lirik di widget musik", "Kalau mati, widget menampilkan sampul", "wLyric", () -> re.accept(true));
                stepper(g, "Ukuran lirik widget", "wSize", 20, 12, 28, 2, x -> x + "", () -> MusicWidget.paint(this));
                link(g, "Pasang widget musik", "Sampul, tombol putar, dan lirik. Tekan lama di layar utama untuk mengubah ukurannya", this::pinMusic);
                toggle(g, "Samakan volume", "Lagu yang terlalu keras dikecilkan", "ytNorm", null);
                toggle(g, "Lewati bagian bukan musik", "Obrolan dan iklan di video musik, data dari SponsorBlock", "ytSkip", false, null);
                toggle(g, "Hemat kuota", "Sekitar 0,4 MB per menit, suara lebih tipis", "ytLow", false, null);
                stepper(g, "Batas cache lagu", "ytCap", 300, 100, 2000, 100, x -> x + " MB", () -> netPool.execute(() -> YtCache.trim(this)));
                link(g, "Kosongkan cache lagu", String.format(Fmt.ID, "%.0f MB terpakai. Unduhan di HP tidak ikut terhapus", YtCache.size(this) / 1048576.0), () -> { YtCache.clear(this); fillPane(); toast("Cache lagu dikosongkan", null, null); });
                String jk = pref.getString("jamendoKey", "");
                link(g, "Jamendo Client ID", jk.isEmpty() ? "Belum diisi. Daftar gratis di developer.jamendo.com" : "Terpasang (" + jk.length() + " karakter)", this::jamendoSheet);
                note = "Tempo tiap lagu dihitung di HP saat aplikasi terbuka. Lagu yang ketukannya tidak jelas tetap ikut urutan biasa.";
                break;
            }
            case "Peta": {
                MapStore m = MapStore.get(this);
                row(g, "Peta detail tersimpan", Ui.tv(this, String.format(Fmt.ID, "%.1f MB", m.size() / 1048576.0), 15, Ui.reg, Ui.dim()));
                stepper(g, "Batas ruang", "mapCap", 50, 10, 300, 10, x -> x + " MB", () -> netPool.execute(m::trim));
                toggle(g, "Peta berwarna", "Air biru dan taman hijau. Kalau mati, peta satu warna", "petaWarna", () -> { MapView.vivid = pref.getBoolean("petaWarna", true); MapView.refresh(); });
                toggle(g, "Putar ulang rute setelah lari", "Tayangan singkat dari awal sampai akhir", "putarUlang", null);
                toggle(g, "Ketinggian rute", "Tanjakan dan turunan tiap lari, dihitung di HP", "tinggi", null);
                toggle(g, "Unduh lewat data seluler", "Kalau mati, peta diunduh sendiri hanya lewat Wi-Fi", "mapCell", false, null);
                link(g, "Unduh peta sekitar sini", "Wilayah 12 x 12 km di sekitar posisimu", () -> {
                    List<Long> need = Double.isNaN(lastLat) ? null : m.around(lastLat, lastLon);
                    if (need == null) toast("Posisimu belum diketahui. Buka tab Lari dulu.", null, null);
                    else if (need.isEmpty()) toast("Peta di sekitar sini sudah lengkap", null, null);
                    else if (m.link() == 0) toast("Tidak ada internet", null, null);
                    else { m.fetch(need); toast("Mengunduh " + need.size() + " petak, " + mb(need), null, null); }
                });
                link(g, "Hapus peta detail", "Peta Indonesia dasar tetap ada", () -> { m.clear(); MapView.refresh(); go(tab); toast("Peta detail dihapus", null, null); });
                note = "Peta dasar seluruh Indonesia sudah ada di aplikasi. Jalan kecil diunduh sekali di tempat kamu lari, lalu bisa dipakai tanpa internet. Kalau penuh, yang paling lama tidak dipakai dibuang.\n\nPeta " + MapStore.CREDIT + ". " + Dem.CREDIT + ".";
                break;
            }
            case "Latihan 5 km": {
                boolean po = pref.getBoolean("planOn", false);
                LinearLayout pr = row(g, "Ikuti latihan 8 minggu", Ui.tv(this, "3 latihan per minggu, sampai lari 30 menit tanpa henti", 15, Ui.reg, Ui.dim()));
                pr.addView(new Ui.Switch(this, po)); Ui.role(pr, "android.widget.Switch"); pr.setStateDescription(po ? "Nyala" : "Mati");
                pr.setOnClickListener(v -> {
                    pref.edit().putBoolean("planOn", !po).apply();
                    if (!po) setTarget(PLAN); else if (target == PLAN) setTarget(0);
                    Reminder.schedule(this); go(tab);
                });
                if (po) planRows(g);
                break;
            }
            case "Sepatu": {
                for (Db.Shoe s : Db.get(this).shoes()) {
                    boolean cur = pref.getLong("shoe", 0) == s.id;
                    link(g, s.name, Fmt.km1(s.total()) + " dari " + s.limit + " km" + (s.retired ? ", pensiun" : s.total() >= s.limit * 1000.0 ? ", waktunya ganti" : cur ? ", sedang dipakai" : ""), () -> shoeSheet(s));
                }
                link(g, "Tambah sepatu", "Jaraknya dihitung otomatis tiap lari", () -> { Db.Shoe s = new Db.Shoe(); s.limit = 500; shoeSheet(s); });
                break;
            }
            case "Target dan badan": {
                stepper(g, "Target mingguan", "goal", 15, 5, 100, 5, x -> x + " km", null);
                stepper(g, "Berat badan", "kg", 60, 35, 150, 1, x -> x + " kg", null);
                note = "Berat badan hanya untuk perkiraan kalori.";
                break;
            }
            case "Island dan widget": {
                TextView is = Ui.tv(this, "", 15, Ui.reg, Ui.dim());
                boolean can = Settings.canDrawOverlays(this), on = can && pref.getBoolean("island", true);
                LinearLayout ir = row(g, "Island", is);
                is.setText(on ? "Jarak dan waktu di bawah notch" : can ? "Mati. Lari tetap tampil di notifikasi" : "Perlu izin. Tanpa izin, lari tampil di notifikasi");
                Ui.Switch sw = new Ui.Switch(this, on); ir.addView(sw);
                Ui.role(ir, "android.widget.Switch"); ir.setStateDescription(on ? "Nyala" : "Mati");
                ir.setOnClickListener(v -> {
                    if (!Settings.canDrawOverlays(this)) {
                        pref.edit().putBoolean("island", true).apply(); overlayAsked = true;
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                        return;
                    }
                    sw.set(!sw.on, true); pref.edit().putBoolean("island", sw.on).apply(); ir.setStateDescription(sw.on ? "Nyala" : "Mati");
                    is.setText(sw.on ? "Jarak dan waktu di bawah notch" : "Mati. Lari tetap tampil di notifikasi");
                });
                android.appwidget.AppWidgetManager wm = getSystemService(android.appwidget.AppWidgetManager.class);
                if (wm.isRequestPinAppWidgetSupported()) link(g, "Pasang widget", "Km minggu ini di layar utama HP", () -> wm.requestPinAppWidget(new ComponentName(this, Widget.class), null, null));
                else note = "Untuk widget km minggu ini, tahan layar utama HP, pilih Widget, lalu Miletape.";
                break;
            }
            case ALL: features(l); break;
            case "Kontak darurat": {
                String num = pref.getString("sosNum", "");
                link(g, num.isEmpty() ? "Pilih dari kontak" : pref.getString("sosName", ""), num.isEmpty() ? "Nomor ini dipakai tombol SOS" : num + ", ketuk untuk mengganti", () -> pick(new Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 13));
                if (!num.isEmpty()) link(g, "Hapus kontak ini", null, () -> { pref.edit().remove("sosNum").remove("sosName").apply(); go(tab); });
                link(g, "Coba SMS darurat", "Membuka aplikasi SMS, belum mengirim apa pun", this::sos);
                note = "Saat lari, tahan tombol SOS sampai aplikasi SMS terbuka berisi posisimu. Kamu sendiri yang menekan kirim. SMS butuh pulsa dan sinyal.";
                break;
            }
            default: {
                long last = pref.getLong("backup", 0);
                if (Drive.account(this) == null) link(g, "Masuk dengan Google", "Cadangan otomatis ke Google Drive milikmu", () -> pick(Drive.choose(), 14));
                else {
                    link(g, Drive.account(this), driveLine(), this::driveSync);
                    link(g, "Cadangkan sekarang", "Otomatis tiap selesai lari dan sekali sehari", this::driveSync);
                    link(g, "Keluar", "Cadangan di Drive dan riwayat di HP tetap ada", () -> { Drive.leave(this); go(tab); });
                    link(g, "Hapus cadangan di Drive", "Riwayat di HP ini tetap ada", () -> toast("Hapus cadangan di Drive?", "Hapus", this::driveWipe));
                }
                link(g, "Simpan ke file", last == 0 ? "Belum pernah dicadangkan" : "Terakhir " + Fmt.date(last, "d MMMM yyyy, HH.mm"), () -> {
                    if (Db.get(this).runs().isEmpty()) { toast("Belum ada lari untuk dicadangkan", null, null); return; }
                    pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_TITLE, "miletape-" + Fmt.date(System.currentTimeMillis(), "yyyy-MM-dd") + ".miletape"), 10);
                });
                link(g, "Pulihkan dari file", "Digabung, riwayat lama tetap ada", () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 11));
                note = "Kalau aplikasi dihapus, riwayat di HP ikut terhapus. Pasang lagi lalu masuk dengan akun yang sama untuk mengembalikannya. Cadangan berisi lari beserta koordinatnya, rute, sepatu, rencana, dan selera musik. File lagu dan peta tidak ikut. Miletape hanya bisa membuka file buatannya sendiri di Drive-mu.";
            }
        }
        if (note != null) l.addView(Ui.tv(this, note, 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 16, 0, 0));
        ScrollView s = new ScrollView(this); s.setVerticalScrollBarEnabled(false); s.setClipToPadding(false); s.setPadding(0, 0, 0, botIn); s.addView(l);
        paneView.addView(s, new FrameLayout.LayoutParams(-1, -1));
        View a = new View(this); a.setBackgroundColor(Ui.bg); paneView.addView(a, new FrameLayout.LayoutParams(-1, topIn));
        if (keep > 0) s.post(() -> s.scrollTo(0, keep));
    }

    private void planRows(LinearLayout pl) {
        LinearLayout dr = row(pl, "Hari pengingat", null);
        dr.setOrientation(LinearLayout.VERTICAL); dr.setGravity(Gravity.START);
        dr.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        LinearLayout ds = Ui.row(this);
        String[] dn = {"Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min"};
        for (int i = 0; i < 7; i++) {
            int bit = 1 << i;
            TextView t = Ui.tv(this, dn[i], 14, Ui.med, Ui.fg); t.setGravity(Gravity.CENTER); Ui.role(t, "android.widget.CheckBox");
            Runnable pt = () -> { boolean dy = (pref.getInt("planDays", Plan.DAYS) & bit) != 0; t.setBackground(Ui.round(dy ? Ui.fg : Ui.a(Ui.fg, 22), 13)); t.setTextColor(dy ? Ui.bg : Ui.fg); t.setSelected(dy); };
            pt.run();
            t.setOnClickListener(v -> { pref.edit().putInt("planDays", pref.getInt("planDays", Plan.DAYS) ^ bit).apply(); pt.run(); Reminder.schedule(this); });
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, Ui.dp(46), 1); if (i > 0) q.leftMargin = Ui.dp(5);
            ds.addView(t, q);
        }
        dr.addView(ds, Ui.lp(-1, -2, 0, 10, 0, 2));
        stepper(pl, "Jam pengingat", "planHour", 6, 4, 21, 1, x -> String.format(Locale.US, "%02d.00", x), () -> Reminder.schedule(this));
        LinearLayout wr = row(pl, "Mulai dari minggu", Ui.tv(this, "Lompat kalau minggu awal terlalu ringan", 15, Ui.reg, Ui.dim()));
        for (int dir : new int[]{-1, 1}) {
            TextView b2 = Ui.tv(this, dir < 0 ? "\u2212" : "+", 24, Ui.med, Ui.fg);
            b2.setGravity(Gravity.CENTER); b2.setBackground(Ui.round(Ui.a(Ui.fg, 26), 22)); Ui.press(b2); Ui.role(b2, "android.widget.Button");
            b2.setContentDescription(dir < 0 ? "Minggu sebelumnya" : "Minggu berikutnya");
            b2.setOnClickListener(v -> { pref.edit().putInt("planDone", (Math.max(1, Math.min(Plan.WEEKS, Plan.week(pref.getInt("planDone", 0)) + dir)) - 1) * Plan.PER_WEEK).apply(); go(tab); });
            if (dir > 0) { TextView wv = Ui.tv(this, "" + Plan.week(pref.getInt("planDone", 0)), 17, Ui.semi, Ui.fg); wv.setGravity(Gravity.CENTER); wr.addView(wv, new LinearLayout.LayoutParams(Ui.dp(40), -2)); }
            wr.addView(b2, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        }
    }

    LinearLayout row(LinearLayout g, String t, TextView sub) {
        if (g.getChildCount() > 0) { View s = new View(this); s.setBackgroundColor(Ui.line()); g.addView(s, new LinearLayout.LayoutParams(-1, 1)); }
        LinearLayout r = Ui.row(this);
        r.setMinimumHeight(Ui.dp(60)); r.setPadding(0, Ui.dp(11), 0, Ui.dp(11));
        LinearLayout x = Ui.col(this);
        x.addView(Ui.tv(this, t, 17, Ui.med, Ui.fg));
        if (sub != null) x.addView(sub, Ui.lp(-1, -2, 0, 3, 0, 0));
        LinearLayout.LayoutParams p = Ui.w(1); p.rightMargin = Ui.dp(12);
        r.addView(x, p);
        g.addView(r);
        return r;
    }

    private void toggle(LinearLayout g, String t, String sub, String key, Runnable then) { toggle(g, t, sub, key, true, then); }

    private void toggle(LinearLayout g, String t, String sub, String key, boolean def, Runnable then) {
        LinearLayout r = row(g, t, Ui.tv(this, sub, 15, Ui.reg, Ui.dim()));
        Ui.Switch s = new Ui.Switch(this, pref.getBoolean(key, def)); r.addView(s);
        Ui.role(r, "android.widget.Switch"); r.setStateDescription(s.on ? "Nyala" : "Mati");
        r.setOnClickListener(v -> {
            s.set(!s.on, true); pref.edit().putBoolean(key, s.on).apply(); r.setStateDescription(s.on ? "Nyala" : "Mati");
            if (then != null) then.run();
        });
    }

    private void stepper(LinearLayout g, String t, String key, int def, int min, int max, int step, java.util.function.IntFunction<String> f, Runnable then) {
        TextView val = Ui.tv(this, f.apply(pref.getInt(key, def)), 17, Ui.semi, Ui.fg); val.setGravity(Gravity.CENTER);
        LinearLayout r = row(g, t, null);
        for (int dir : new int[]{-1, 1}) {
            TextView b = Ui.tv(this, dir < 0 ? "−" : "+", 24, Ui.med, Ui.fg);
            b.setGravity(Gravity.CENTER); b.setBackground(Ui.round(Ui.a(Ui.fg, 26), 22)); Ui.press(b); Ui.role(b, "android.widget.Button");
            b.setContentDescription((dir < 0 ? "Kurangi " : "Tambah ") + t);
            b.setOnClickListener(v -> {
                int n = Math.max(min, Math.min(max, pref.getInt(key, def) + dir * step));
                pref.edit().putInt(key, n).apply(); val.setText(f.apply(n));
                if (then != null) then.run();
            });
            if (dir > 0) r.addView(val, new LinearLayout.LayoutParams(Ui.dp(76), -2));
            r.addView(b, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        }
    }

    private void tryVoice(TextView info) {
        if (test == null) test = new Voice(this);
        Voice t = test;
        t.onStatus = () -> {
            info.setText(t.status == Voice.READY ? "Suara Indonesia terpasang" : "Suara Indonesia belum ada di HP. Tiap 1 km HP akan bergetar");
            if (t.status == Voice.READY) t.say("1 kilometer. Waktu 6 menit 30 detik."); else t.buzz(0, 250);
        };
        if (t.status == Voice.LOADING) info.setText("Memeriksa suara"); else t.onStatus.run();
    }

    void pick(Intent i, int code) {
        try { startActivityForResult(i, code); } catch (ActivityNotFoundException e) { toast("Tidak ada aplikasi File di HP ini", null, null); }
    }

    @Override protected void onActivityResult(int code, int res, Intent data) {
        if (code == 14 || code == 15) {
            String n = data == null ? null : data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME);
            if (res != RESULT_OK || code == 14 && n == null) { if (code == 15 && pref.getLong("driveAt", 0) == 0) Drive.leave(this); onbSaid = "Belum jadi masuk."; if (tabs != null) go(tab); if (onbView != null) onbPaint.run(); else toast("Belum jadi masuk", null, null); return; }
            if (code == 14) Drive.join(this, n);
            driveSync(); return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null || code < 10 || code > 13) return;
        Uri u = data.getData();
        if (code == 12) { photo(u); return; }
        if (code == 13) {
            String[] q = {android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER, android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
            try (android.database.Cursor c = getContentResolver().query(u, q, null, null, null)) {
                if (c != null && c.moveToFirst()) pref.edit().putString("sosNum", c.getString(0)).putString("sosName", c.getString(1)).apply();
            } catch (SecurityException e) { toast("Kontak tidak bisa dibaca", null, null); }
            if (tabs != null) go(tab);
            return;
        }
        new Thread(() -> {
            String msg;
            try {
                if (code == 10) {
                    java.io.OutputStream o = getContentResolver().openOutputStream(u, "wt");
                    if (o == null) throw new java.io.IOException();
                    int n = Backup.write(this, o);
                    pref.edit().putLong("backup", System.currentTimeMillis()).apply();
                    msg = n + " lari tersimpan di file cadangan";
                } else {
                    java.io.InputStream in = getContentResolver().openInputStream(u);
                    if (in == null) throw new java.io.IOException();
                    int[] n = Backup.read(this, in);
                    msg = n[0] == 0 ? "Semua lari di file ini sudah ada" : n[0] + " lari dipulihkan" + (n[1] > 0 ? ", " + n[1] + " sudah ada" : "");
                }
            } catch (java.io.IOException | RuntimeException e) {
                android.util.Log.w("jejak", "cadangan", e);
                msg = code == 10 ? "Gagal menyimpan cadangan. Coba folder lain." : "File ini bukan cadangan Miletape, atau rusak. Riwayatmu tidak berubah.";
            }
            String m = msg;
            runOnUiThread(() -> { if (tabs != null && !isDestroyed()) { go(tab); toast(m, null, null); } });
        }).start();
    }

    private String driveLine() {
        String e = pref.getString("driveErr", null); long t = pref.getLong("driveAt", 0);
        return Drive.busy ? "Sedang mencadangkan" : e != null ? e : t == 0 ? "Belum dicadangkan" : "Dicadangkan " + Fmt.date(t, "d MMMM yyyy, HH.mm");
    }

    private void driveSync() {
        if (Drive.busy) return;
        if (RunService.live != null) { toast("Dicadangkan setelah lari selesai", null, null); return; }
        Drive.busy = true; go(tab); if (onbView == null) toast("Mencadangkan ke Drive", null, null); else if (onbPaint != null) onbPaint.run();
        driveDo(() -> { int n = Drive.sync(this); Drive.schedule(this); return n > 0 ? n + " lari dipulihkan dari Drive" : "Sudah dicadangkan ke Drive"; });
    }
    private void driveWipe() { driveDo(() -> { Drive.wipe(this); return "Cadangan di Drive dihapus, dan kamu sudah keluar"; }); }

    private void driveDo(java.util.concurrent.Callable<String> job) {
        new Thread(() -> {
            String m; Intent ask = null; boolean ok = false;
            try { m = job.call(); ok = true; }
            catch (Drive.Ask e) { m = null; ask = e.i; }
            catch (Drive.Said e) { m = e.getMessage(); if (e.out && pref.getLong("driveAt", 0) == 0) Drive.leave(this); }
            catch (Exception e) { android.util.Log.w("jejak", "drive", e); m = "Drive belum bisa dihubungi. Dicoba lagi nanti."; Drive.schedule(this); }
            Drive.busy = false; String s = m; Intent i = ask; boolean good = ok;
            runOnUiThread(() -> {
                if (tabs == null || isDestroyed()) return;
                if (i != null) { i.setFlags(i.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK); pick(i, 15); return; }
                go(tab);
                if (onbView != null) { // cadangan harian bisa langsung menyusul, jadi keberhasilannya tidak dilihat dari Drive.busy
                    if (onbStep == 0 && good) onboard(1, 1); else if (onbStep == 0) { onbSaid = s; onbPaint.run(); }
                    if (!s.contains("dipulihkan")) return;
                }
                toast(s, null, null);
            });
        }, "drive").start();
    }

    private void photo(Uri u) {
        if (share == null) return;
        netPool.execute(() -> {
            Bitmap b = null;
            try {
                b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(getContentResolver(), u), (d, i, x) -> {
                    int k = Math.max(1, Math.min(i.getSize().getWidth() / 1080, i.getSize().getHeight() / 1350));
                    d.setTargetSampleSize(k); d.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            } catch (java.io.IOException | RuntimeException e) { android.util.Log.w("jejak", "foto", e); }
            Bitmap q = b;
            h.post(() -> { if (q == null) toast("Foto ini tidak bisa dibuka", null, null); else if (share != null && !isDestroyed()) share.photo(q); });
        });
    }

    // ---------- Musik ----------

    private boolean audioOk() { return checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    private View music() {
        LinearLayout head = Ui.col(this);
        head.setPadding(Ui.dp(20), topIn + Ui.dp(18), Ui.dp(20), Ui.dp(10));
        head.addView(title("Musik"));

        int[] modes = {2, 3, 0};
        head.addView(seg(new String[]{"Jelajah", "Koleksi", "Di HP"}, musicMode == 2 ? 0 : musicMode == 3 ? 1 : 2, k -> { musicMode = modes[k]; go(2); }), Ui.lp(-1, -2, 0, 14, 0, 0));
        if (musicMode == 2) return yt.explore(head);
        if (musicMode == 3) return yt.library(head);

        if (musicMode == 1) return musicHome(head);
        return musicLocal(head);
    }

    private View musicLocal(LinearLayout head) {
        List<MusicService.Song> songs = audioOk() ? MusicService.library(this) : new ArrayList<>();
        head.addView(Ui.tv(this, !audioOk() ? "Putar lagu yang tersimpan di HP sambil lari, tanpa internet."
                : songs.isEmpty() ? "Belum ada lagu di HP. Unduh dari Jelajah atau salin MP3 ke folder Music." : songs.size() + " lagu di HP", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 10, 0, 0));
        if (!audioOk() || !songs.isEmpty()) {
            TextView b = Ui.button(this, audioOk() ? "Putar acak" : "Tampilkan lagu di HP", Ui.AC, Ui.INK, 54);
            b.setOnClickListener(v -> { if (audioOk()) MusicService.begin(this, songs, 0, true); else askAudio(); });
            head.addView(b, Ui.lp(-1, Ui.dp(54), 0, 14, 0, 4));
        }
        Map<Long, Integer> bpm = Db.get(this).tempos();
        List<MusicService.Song> fit = new ArrayList<>();
        for (MusicService.Song s : songs) if (bpm.getOrDefault(s.id, 0) > 0 && Tempo.off(bpm.get(s.id), 165) <= 15) fit.add(s);
        if (fit.size() >= 3) {
            TextView b = Ui.button(this, "Putar " + fit.size() + " lagu bertempo lari", Ui.a(Ui.fg, 26), Ui.fg, 54);
            b.setOnClickListener(v -> MusicService.begin(this, fit, 0, true));
            head.addView(b, Ui.lp(-1, Ui.dp(54), 0, 6, 0, 4));
        }
        if (audioOk()) Beat.scan(this, songs, () -> h.post(() -> { if (songList != null) { bpm.putAll(Db.get(this).tempos()); songList.notifyDataSetChanged(); } }));
        TextView goHome = Ui.button(this, "Katalog musik terbuka", Ui.a(Ui.fg, 22), Ui.fg, 50);
        goHome.setOnClickListener(v -> { musicMode = 1; if (musicFeed == null && !musicLoading) loadFeed(); go(2); });
        head.addView(goHome, Ui.lp(-1, Ui.dp(50), 0, 10, 0, 0));
        if (songs.isEmpty()) return yt.withMini(scroll(head, 58), 62);
        ListView lv = new ListView(this);
        lv.setDivider(null); lv.setSelector(new ColorDrawable(0)); lv.setVerticalScrollBarEnabled(false);
        lv.addHeaderView(head, null, false);
        lv.setClipToPadding(false); lv.setPadding(0, 0, 0, Ui.dp(58 + 84) + botIn);
        songList = new BaseAdapter() {
            @Override public int getCount() { return songs.size(); }
            @Override public Object getItem(int i) { return songs.get(i); }
            @Override public long getItemId(int i) { return songs.get(i).id; }
            @Override public View getView(int i, View old, ViewGroup g) {
                MusicService.Song s = songs.get(i);
                boolean on = MusicService.live != null && MusicService.live.song().id == s.id;
                LinearLayout l = Ui.row(MainActivity.this);
                l.setMinimumHeight(Ui.dp(64)); l.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), Ui.dp(8));
                LinearLayout m = Ui.col(MainActivity.this);
                m.addView(one(Ui.tv(MainActivity.this, s.title, 17, on ? Ui.semi : Ui.med, on ? Ui.ac() : Ui.fg)));
                m.addView(one(Ui.tv(MainActivity.this, s.artist + (bpm.getOrDefault(s.id, 0) > 0 ? ", " + bpm.get(s.id) + " bpm" : ""), 15, Ui.reg, Ui.dim())), Ui.lp(-1, -2, 0, 2, 0, 0));
                l.addView(m, Ui.w(1));
                l.addView(Ui.tv(MainActivity.this, Fmt.time(s.dur), 15, Ui.reg, Ui.dim()), Ui.lp(-2, -2, 14, 0, 0, 0));
                l.setOnClickListener(v -> MusicService.begin(MainActivity.this, songs, i, false)); Ui.role(l, "android.widget.Button");
                return l;
            }
        };
        lv.setAdapter(songList);
        return yt.withMini(lidded(lv), 62);
    }

    private View musicHome(LinearLayout head) {
        LinearLayout searchRow = Ui.row(this);
        EditText qBox = input("Cari lagu atau playlist", musicQuery, 80);
        qBox.setSingleLine(true);
        qBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        TextView searchBtn = Ui.button(this, "Cari", Ui.AC, Ui.INK, 48);
        searchBtn.setPadding(Ui.dp(18), 0, Ui.dp(18), 0);
        Runnable runSearch = () -> { musicQuery = qBox.getText().toString().trim(); loadFeed(); };
        searchBtn.setOnClickListener(v -> runSearch.run());
        qBox.setOnEditorActionListener((v, act, ev) -> { runSearch.run(); return true; });
        searchRow.addView(qBox, Ui.w(1));
        searchRow.addView(searchBtn, Ui.lp(-2, Ui.dp(48), 8, 0, 0, 0));
        head.addView(searchRow, Ui.lp(-1, -2, 0, 12, 0, 0));

        LinearLayout chips = Ui.row(this);
        String[] keys = {"all", "audius", "archive", "jamendo"};
        String[] labels = {"Semua", "Audius", "Archive", "Jamendo"};
        for (int i = 0; i < keys.length; i++) {
            String sk = keys[i];
            boolean on = musicSrc.equals(sk);
            TextView ch = Ui.tv(this, labels[i], 14, on ? Ui.semi : Ui.med, on ? Ui.bg : Ui.fg);
            ch.setGravity(Gravity.CENTER);
            ch.setBackground(Ui.round(on ? Ui.fg : Ui.a(Ui.fg, 20), 14));
            ch.setOnClickListener(v -> { if (!musicSrc.equals(sk)) { musicSrc = sk; loadFeed(); } });
            Ui.role(ch, "android.widget.Button");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(44), 1);
            if (i > 0) lp.leftMargin = Ui.dp(6);
            chips.addView(ch, lp);
        }
        head.addView(chips, Ui.lp(-1, -2, 0, 10, 0, 4));

        LinearLayout body = Ui.col(this);
        body.addView(head);
        LinearLayout content = Ui.col(this);
        content.setPadding(Ui.dp(20), Ui.dp(4), Ui.dp(20), Ui.dp(16));
        body.addView(content);

        if ("jamendo".equals(musicSrc) && pref.getString("jamendoKey", "").trim().isEmpty()) {
            LinearLayout jc = Ui.col(this);
            jc.addView(Ui.tv(this, "Jamendo butuh Client ID", 17, Ui.semi, Ui.fg));
            jc.addView(Ui.tv(this, "Daftar gratis di developer.jamendo.com untuk mendapat Client ID, lalu tempel di sini agar katalog Jamendo aktif.", 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 6, 0, 12));
            TextView jb = Ui.button(this, "Isi Client ID", Ui.AC, Ui.INK, 48);
            jb.setOnClickListener(v -> jamendoSheet());
            jc.addView(jb);
            content.addView(jc, Ui.lp(-1, -2, 0, 8, 0, 12));
        }

        if (musicLoading) {
            content.addView(Ui.tv(this, "Memuat daftar lagu dan playlist", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 4, 16, 4, 16));
            return scroll(body, 58);
        }
        if (musicError != null) {
            LinearLayout ec = Ui.col(this);
            ec.addView(Ui.tv(this, musicError, 16, Ui.med, Ui.fg));
            TextView rb = Ui.button(this, "Coba lagi", Ui.AC, Ui.INK, 46);
            rb.setOnClickListener(v -> loadFeed());
            ec.addView(rb, Ui.lp(-1, Ui.dp(46), 0, 12, 0, 0));
            content.addView(ec, Ui.lp(-1, -2, 0, 8, 0, 12));
            return scroll(body, 58);
        }
        if (musicFeed == null) {
            loadFeed();
            return scroll(body, 58);
        }
        if (musicFeed.note != null && !musicFeed.note.isEmpty()) {
            content.addView(Ui.tv(this, musicFeed.note, 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 4, 4, 4, 10));
        }

        if (!musicFeed.playlists.isEmpty()) {
            content.addView(Ui.tv(this, "Playlist pilihan", 20, Ui.semi, Ui.fg), Ui.lp(-1, -2, 0, 14, 0, 4));
            for (MusicCatalog.Playlist pl : musicFeed.playlists) {
                if (content.getChildAt(content.getChildCount() - 1) instanceof LinearLayout) line(content);
                LinearLayout row = Ui.row(this);
                row.setMinimumHeight(Ui.dp(68));
                LinearLayout txt = Ui.col(this);
                txt.addView(one(Ui.tv(this, pl.title, 17, Ui.med, Ui.fg)));
                txt.addView(one(Ui.tv(this, MusicCatalog.sourceLabel(pl.source) + ", " + pl.subtitle + (pl.trackCount > 0 ? ", " + pl.trackCount + " lagu" : ""), 15, Ui.reg, Ui.dim())), Ui.lp(-1, -2, 0, 3, 0, 0));
                row.addView(txt, Ui.w(1));
                row.addView(Ui.icon(this, R.drawable.ic_fwd, Ui.dim()), Ui.lp(Ui.dp(24), Ui.dp(24), 8, 0, 0, 0));
                row.setOnClickListener(v -> playlistSheet(pl));
                Ui.role(row, "android.widget.Button");
                content.addView(row);
            }
        }

        if (!musicFeed.tracks.isEmpty()) {
            content.addView(Ui.tv(this, "Lagu", 20, Ui.semi, Ui.fg), Ui.lp(-1, -2, 0, 24, 0, 4));
            for (MusicCatalog.Track tr : musicFeed.tracks) {
                if (content.getChildAt(content.getChildCount() - 1) instanceof LinearLayout) line(content);
                content.addView(remoteTrackRow(tr, null));
            }
        }

        if (musicFeed.playlists.isEmpty() && musicFeed.tracks.isEmpty()) {
            content.addView(Ui.tv(this, "Tidak ada hasil. Coba kata kunci lain.", 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 4, 16, 4, 16));
        }

        return scroll(body, 58);
    }

    private final Map<TextView, String> dlBtns = new WeakHashMap<>();

    /** Tombol unduh diperbarui di tempat, jadi daftar tidak dibangun ulang tiap persen. */
    private void paintDl(TextView btn, String k) {
        boolean ok = DownloadService.isDone(k), busy = DownloadService.isDownloading(k), queued = DownloadService.isQueued(k);
        btn.setText(busy ? DownloadService.progress() + "%" : queued ? "Antre" : ok ? "Tersimpan" : DownloadService.isFailed(k) ? "Ulangi" : "Unduh");
        btn.setTextColor(ok || queued ? Ui.dim() : Ui.fg); btn.setTypeface(ok || queued ? Ui.reg : Ui.semi);
    }

    private LinearLayout remoteTrackRow(MusicCatalog.Track tr, Runnable onDone) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(68));
        LinearLayout txt = Ui.col(this);
        txt.addView(one(Ui.tv(this, tr.title, 17, Ui.med, Ui.fg)));
        String dur = tr.durationSec > 0 ? ", " + Fmt.time(tr.durationSec * 1000L) : "";
        txt.addView(one(Ui.tv(this, tr.artist + ", " + MusicCatalog.sourceLabel(tr.source) + dur, 15, Ui.reg, Ui.dim())), Ui.lp(-1, -2, 0, 3, 0, 0));
        row.addView(txt, Ui.w(1));

        String k = DownloadService.key(tr);
        TextView btn = Ui.tv(this, "Unduh", 15, Ui.semi, Ui.fg);
        btn.setGravity(Gravity.CENTER_VERTICAL | Gravity.END); btn.setMinWidth(Ui.dp(72));
        paintDl(btn, k);
        dlBtns.put(btn, k);
        btn.setOnClickListener(v -> {
            if (DownloadService.isDownloading(k) || DownloadService.isQueued(k)) return;
            DownloadService.enqueue(this, tr);
        });
        Ui.role(btn, "android.widget.Button");
        row.addView(btn, Ui.lp(-2, Ui.dp(56), 10, 0, 0, 0));
        return row;
    }

    private void loadFeed() {
        musicLoading = true;
        musicError = null;
        if (tab == 2) go(2);
        String src = musicSrc, q = musicQuery, jk = pref.getString("jamendoKey", "");
        netPool.execute(() -> {
            try {
                MusicCatalog.Feed f = MusicCatalog.fetch(src, q, jk);
                h.post(() -> { musicLoading = false; musicFeed = f; if (tab == 2) go(2); });
            } catch (Exception e) {
                h.post(() -> { musicLoading = false; musicError = "Gagal terhubung ke katalog musik."; if (tab == 2) go(2); });
            }
        });
    }

    private void playlistSheet(MusicCatalog.Playlist pl) {
        LinearLayout l = openSheet(pl.title);
        l.addView(Ui.tv(this, MusicCatalog.sourceLabel(pl.source) + ", " + pl.subtitle, 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 12));
        LinearLayout box = Ui.col(this);
        box.addView(Ui.tv(this, "Memuat isi playlist", 15, Ui.reg, Ui.dim()));
        l.addView(box);
        String jk = pref.getString("jamendoKey", "");
        netPool.execute(() -> {
            try {
                List<MusicCatalog.Track> tracks = MusicCatalog.fetchPlaylistTracks(pl, jk);
                h.post(() -> {
                    if (sheet == null) return;
                    box.removeAllViews();
                    if (tracks.isEmpty()) {
                        box.addView(Ui.tv(this, "Playlist ini tidak memiliki lagu yang bisa diunduh.", 15, Ui.reg, Ui.dim()));
                        return;
                    }
                    TextView allBtn = Ui.button(this, "Unduh semua (" + tracks.size() + ")", Ui.AC, Ui.INK, 50);
                    allBtn.setOnClickListener(v -> {
                        DownloadService.enqueueAll(this, tracks);
                        toast(tracks.size() + " lagu masuk antrean unduhan", null, null);
                    });
                    box.addView(allBtn, Ui.lp(-1, Ui.dp(50), 0, 0, 0, 12));
                    for (MusicCatalog.Track tr : tracks) {
                        if (box.getChildCount() > 1) line(box);
                        box.addView(remoteTrackRow(tr, null));
                    }
                });
            } catch (Exception e) {
                h.post(() -> {
                    if (sheet == null) return;
                    box.removeAllViews();
                    box.addView(Ui.tv(this, "Gagal memuat isi playlist.", 15, Ui.reg, Ui.dim()));
                });
            }
        });
    }

    private void jamendoSheet() {
        LinearLayout l = openSheet("Jamendo Client ID");
        l.addView(Ui.tv(this, "Buat aplikasi gratis di developer.jamendo.com lalu salin Client ID ke sini.", 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 12));
        EditText e = input("Contoh: 56d30c95", pref.getString("jamendoKey", ""), 64);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        l.addView(e, Ui.lp(-1, -2, 0, 0, 0, 14));
        TextView save = Ui.button(this, "Simpan", Ui.AC, Ui.INK, 52);
        save.setOnClickListener(v -> {
            pref.edit().putString("jamendoKey", e.getText().toString().trim()).apply();
            closeSheet();
            if (tab == 2) loadFeed(); else go(tab);
        });
        l.addView(save);
    }

    void line(LinearLayout g) { View s = new View(this); s.setBackgroundColor(Ui.line()); g.addView(s, new LinearLayout.LayoutParams(-1, 1)); }

    static TextView one(TextView t) { t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END); return t; }

    ImageView tool(int res, String desc, int color, Runnable run) {
        ImageView i = Ui.icon(this, res, color);
        i.setContentDescription(desc); Ui.role(i, "android.widget.Button"); Ui.press(i);
        i.setOnClickListener(v -> run.run());
        return i;
    }

    private void askAudio() {
        if (pref.getBoolean("askedAudio", false) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_AUDIO)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            return;
        }
        pref.edit().putBoolean("askedAudio", true).apply();
        requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO}, 3);
    }

    private void playAll() {
        List<MusicService.Song> l = MusicService.library(this);
        if (l.isEmpty()) toast("Belum ada lagu di HP. Buka tab Musik untuk caranya.", null, null); else MusicService.begin(this, l, 0, true);
    }

    /** Baris musik di layar lari. Mengendalikan lagu sendiri, atau aplikasi lain yang sedang memutar. */
    private View songRow() {
        LinearLayout l = Ui.row(this);
        ImageView mi = Ui.icon(this, R.drawable.ic_music, Ui.fg); rIcons.add(mi); l.addView(mi, new LinearLayout.LayoutParams(Ui.dp(28), -1));
        rSong = one(rText("", 16, Ui.med, true));
        rSong.setOnClickListener(v -> yt.show()); rSong.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1); p.leftMargin = Ui.dp(8); l.addView(rSong, p);
        rPlay = tool(R.drawable.ic_play, "Putar musik", Ui.fg, () -> {
            if (MusicService.live != null) MusicService.live.toggle();
            else if (extMusic) key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            else if (MusicService.resume(this, true)) return;
            else if (audioOk()) playAll(); else askAudio();
        });
        l.addView(rPlay, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52))); rIcons.add(rPlay);
        ImageView nx = tool(R.drawable.ic_next, "Lagu berikutnya", Ui.fg, () -> {
            if (MusicService.live != null) MusicService.live.skip(); else if (extMusic) key(android.view.KeyEvent.KEYCODE_MEDIA_NEXT);
        });
        rIcons.add(nx);
        l.addView(nx, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        return l;
    }

    private void key(int code) {
        android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        h.postDelayed(this::paintSong, 400);
    }

    private void paintSong() {
        if (recView == null || rSong == null) return;
        MusicService m = MusicService.live;
        boolean active = MusicService.otherPlaying(this);
        if (m != null) extMusic = false; else if (active) extMusic = true;
        boolean on = m != null ? m.playing() : active;
        MusicService.Saved old = m == null && !extMusic ? MusicService.saved(this) : null;
        rSong.setText(m != null ? m.song().title : extMusic ? "Musik dari aplikasi lain" : old != null ? old.song().title : "Putar musik");
        rPlay.setImageResource(on ? R.drawable.ic_pause : R.drawable.ic_play); rPlay.setContentDescription(on ? "Jeda musik" : "Putar musik");
    }

    // ---------- Bagian bersama ----------

    private View backRow() {
        LinearLayout back = Ui.row(this);
        back.addView(Ui.icon(this, R.drawable.ic_back, Ui.fg), Ui.lp(Ui.dp(28), Ui.dp(48), -6, 0, 0, 0));
        back.addView(Ui.tv(this, "Kembali", 17, Ui.med, Ui.fg));
        back.setPadding(0, 0, Ui.dp(16), 0);
        back.setOnClickListener(v -> closeDetail()); Ui.role(back, "android.widget.Button");
        return back;
    }

    private LinearLayout body() {
        LinearLayout l = Ui.col(this);
        l.setPadding(Ui.dp(20), topIn + Ui.dp(18), Ui.dp(20), Ui.dp(20));
        return l;
    }

    TextView title(String s) { TextView t = Ui.tv(this, s, 34, Ui.semi, Ui.fg); t.setAccessibilityHeading(true); return t; }

    private View scroll(View v, int bottom) {
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false); s.setClipToPadding(false); s.setPadding(0, 0, 0, Ui.dp(bottom) + botIn);
        s.addView(v);
        pageScroll = s;
        return lidded(s);
    }

    /** Tutup area status bar supaya isi yang digulir tidak menabrak jam dan notch. Alas tab bar juga. */
    View lidded(View v) {
        FrameLayout f = new FrameLayout(this);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        View a = new View(this); a.setBackgroundColor(Ui.bg);
        f.addView(a, new FrameLayout.LayoutParams(-1, topIn));
        View b = new View(this); b.setBackgroundColor(Ui.bg);
        f.addView(b, new FrameLayout.LayoutParams(-1, Ui.dp(58) + botIn, Gravity.BOTTOM));
        return f;
    }

    private TextView stat(LinearLayout r, String v, String label, int sp) {
        LinearLayout c = Ui.col(this);
        TextView t = Ui.tv(this, v, sp, Ui.semi, Ui.fg); t.setMaxLines(1);
        c.addView(t); c.addView(Ui.tv(this, label, 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 3, 0, 0));
        r.addView(c, Ui.w(1));
        return t;
    }

    private void slideIn(View v, long ms) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        v.setTranslationY(root.getHeight()); v.animate().translationY(0).setDuration(ms).setInterpolator(Ui.OUT);
    }

    private void slideOut(View v) {
        if (!ValueAnimator.areAnimatorsEnabled()) { root.removeView(v); return; }
        v.animate().translationY(root.getHeight()).setDuration(180).setInterpolator(Ui.IN).withEndAction(() -> root.removeView(v));
    }

    void toast(String s, String action, Runnable run) {
        toastBox.removeAllViews();
        toastBox.bringToFront();
        // Naik di atas panel bawah supaya tombolnya tidak tertutup. Ditunda karena panelnya mungkin baru dibuat.
        root.post(() -> toastBox.setPadding(Ui.dp(16), 0, Ui.dp(16), onbView != null ? botIn + Ui.dp(94) : recView != null ? rPanel.getHeight() + Ui.dp(12) : detail == null && tab == 0 && homePanel != null ? homePanel.getHeight() + Ui.dp(12) : Ui.dp(detail != null ? 92 : 70) + botIn));
        LinearLayout l = Ui.row(this);
        l.setBackground(Ui.round(Ui.fg, 18)); l.setPadding(Ui.dp(18), 0, Ui.dp(6), 0); l.setMinimumHeight(Ui.dp(54));
        l.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView t = Ui.tv(this, s, 16, Ui.med, Ui.bg); t.setPadding(0, Ui.dp(10), Ui.dp(12), Ui.dp(10));
        l.addView(t, Ui.w(1));
        if (action != null) {
            TextView b = Ui.tv(this, action, 16, Ui.semi, Ui.bg);
            b.setGravity(Gravity.CENTER); b.setPadding(Ui.dp(14), 0, Ui.dp(14), 0); Ui.role(b, "android.widget.Button");
            b.setOnClickListener(v -> { toastBox.removeAllViews(); run.run(); });
            l.addView(b, new LinearLayout.LayoutParams(-2, Ui.dp(54)));
        }
        toastBox.addView(l, new FrameLayout.LayoutParams(-1, -2));
        h.postDelayed(() -> toastBox.removeView(l), action == null ? 4000 : 7000);
    }

    // ---------- Pembaruan aplikasi ----------

    private boolean updAsked;

    /** Internet dipakai paling sering dua kali sehari, dan tidak pernah saat lari. Satu pesan per versi. */
    private void lookUpdate() {
        if (RunService.live != null || onbView != null || tour != null || !pref.getBoolean("upCheck", true)) return;
        if (!Update.stale(this)) { tellUpdate(Update.known(this)); return; }
        netPool.execute(() -> {
            try { Update.Rel r = Update.check(this); h.post(() -> tellUpdate(r)); } catch (Exception e) { android.util.Log.d("jejak", "cek pembaruan: " + e); }
        });
    }

    private void tellUpdate(Update.Rel r) {
        if (r == null || !shown || recView != null || sheet != null || tour != null || r.name.equals(pref.getString("upTold", ""))) return;
        pref.edit().putString("upTold", r.name).apply();
        toast("Miletape " + r.name + " tersedia", "Perbarui", this::updateSheet);
        if (tab == 3 && detail == null) go(3);
    }

    private void updateSheet() {
        Update.Rel r = Update.known(this);
        LinearLayout l = openSheet(r == null ? "Versi aplikasi" : "Miletape " + r.name + " tersedia"); FrameLayout mine = sheet;
        TextView t = Ui.tv(this, r == null ? "Miletape " + Update.mine(this) + "." : "Versi di HP ini " + Update.mine(this) + ". Unduhannya " + Update.mb(r) + ". Miletape tertutup sebentar saat dipasang, dan riwayat larimu tetap ada.", 16, Ui.reg, Ui.dim());
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); l.addView(t, Ui.lp(-1, -2, 0, 0, 0, 6));
        if (r == null) {
            boolean[] busy = {false};
            wide(l, "Cek versi baru", true, () -> {
                if (busy[0]) return; busy[0] = true; t.setText("Mengecek");
                netPool.execute(() -> {
                    Update.Rel n = null; boolean ok = true; try { n = Update.check(this); } catch (Exception e) { ok = false; }
                    Update.Rel q = n; boolean k = ok;
                    h.post(() -> { busy[0] = false; if (sheet != mine) return; if (q != null) { updateSheet(); if (tab == 3) go(3); } else t.setText(k ? "Miletape " + Update.mine(this) + " sudah versi terbaru." : "Gagal mengecek. Periksa internet."); });
                });
            });
            LinearLayout g = Ui.col(this); l.addView(g, Ui.lp(-1, -2, 0, 10, 0, 0));
            toggle(g, "Kabari kalau ada versi baru", "Dicek sekali sehari", "upCheck", () -> Update.schedule(this));
            return;
        }
        TextView[] b = {null};
        b[0] = wide(l, "Perbarui sekarang", true, () -> {
            if (Update.pct >= 0) return;
            if (RunService.live != null) { t.setText("Lari sedang direkam. Perbarui setelah selesai."); return; }
            if (!getPackageManager().canRequestPackageInstalls()) {
                t.setText("Android perlu izin dulu. Nyalakan izin untuk Miletape di layar berikutnya, kembali ke sini, lalu ketuk Perbarui sekarang lagi.");
                if (b[0].getTag() == null) { b[0].setTag(1); b[0].setText("Buka izin"); return; }
                b[0].setTag(null); b[0].setText("Perbarui sekarang");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName()))); return;
            }
            Update.install(this, r);
        });
        wide(l, "Lihat yang baru", false, () -> { try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.page()))); } catch (ActivityNotFoundException e) { toast("Tidak ada browser di HP ini", null, null); } });
        String[] was = {null};
        Update.listener = () -> {
            if (sheet != mine) return; int p = Update.pct;
            if (p >= 0) { b[0].setText(p >= 100 ? "Memasang" : "Mengunduh " + p + "%"); was[0] = "jalan"; }
            else if (was[0] != null) { was[0] = null; b[0].setText("Perbarui sekarang"); if (Update.error != null) t.setText(Update.error); }
        };
        Update.listener.run();
    }

    // ---------- Volume ----------

    private final Set<View> volBtns = Collections.newSetFromMap(new WeakHashMap<>());
    private View volBar;
    /** Tombol di peta hanya tampil selama ada musik. */
    private void paintVol() { boolean on = MusicService.live != null || MusicService.otherPlaying(this); for (View v : volBtns) if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE); }

    /** Pengganti tombol volume HP. Hilang sendiri 4 detik setelah sentuhan terakhir. */
    void volume() {
        if (volBar != null && volBar.getParent() != null) { toastBox.removeView(volBar); volBar = null; return; }
        toastBox.removeAllViews(); toastBox.bringToFront();
        int pad = yt.playing() ? Ui.dp(326) + botIn : recView != null ? rPanel.getHeight() + Ui.dp(12) : detail == null && tab == 0 && homePanel != null ? homePanel.getHeight() + Ui.dp(12) : Ui.dp(140) + botIn;
        toastBox.setPadding(Ui.dp(16), 0, Ui.dp(16), pad);
        android.media.AudioManager am = getSystemService(android.media.AudioManager.class); int st = android.media.AudioManager.STREAM_MUSIC;
        pad = Math.max(0, Math.min(pad, root.getHeight() - topIn - Ui.dp(270))); toastBox.setPadding(Ui.dp(12), 0, Ui.dp(12), pad);
        LinearLayout l = Ui.col(this); l.setBackground(Ui.round(Ui.fg, 26)); l.setClickable(true); volBar = l;
        VolBar b = new VolBar(this, am.getStreamMaxVolume(st)); b.show(am.getStreamVolume(st));
        Runnable hide = () -> { toastBox.removeView(l); if (volBar == l) volBar = null; };
        Runnable stay = () -> { h.removeCallbacks(hide); h.postDelayed(hide, 4000); };
        java.util.function.IntConsumer set = v -> { MusicService.volume(this, v); b.show(am.getStreamVolume(st)); stay.run(); };
        b.set = set;
        l.addView(tool(R.drawable.ic_vol_up, "Besarkan volume", Ui.bg, () -> set.accept(am.getStreamVolume(st) + 1)), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(48)));
        l.addView(b, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(160)));
        l.addView(tool(R.drawable.ic_vol_down, "Kecilkan volume", Ui.bg, () -> set.accept(am.getStreamVolume(st) - 1)), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(48)));
        // Tegak di sisi kiri, digeser naik turun dengan ibu jari kiri.
        toastBox.addView(l, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.BOTTOM)); stay.run();
        // Tombol fisik yang masih berfungsi juga menggerakkan bar ini.
        h.postDelayed(new Runnable() { @Override public void run() { if (l.getParent() == null) return; if (b.held) stay.run(); else b.show(am.getStreamVolume(st)); h.postDelayed(this, 300); } }, 300);
    }

    /** Bar volume tegak: atas paling keras, bawah paling pelan. */
    private static final class VolBar extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(1); private final int max; private int v = -1; boolean held; java.util.function.IntConsumer set;
        VolBar(Context c, int max) { super(c); this.max = max; setContentDescription("Volume musik"); setFocusable(true); }
        void show(int x) { if (x == v) return; v = x; setStateDescription(Math.round(100f * v / max) + " persen"); invalidate(); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float r = Ui.dp(11), x = getWidth() / 2f, a = r, z = getHeight() - r, y = z - (z - a) * v / max, w = Ui.dp(4);
            p.setColor(Ui.a(Ui.bg, 90)); c.drawRoundRect(x - w, a - w, x + w, z + w, w, w, p);
            p.setColor(Ui.AC); c.drawRoundRect(x - w, y, x + w, z + w, w, w, p); c.drawCircle(x, y, r, p);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            held = e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_MOVE;
            if (!held) return true;
            getParent().requestDisallowInterceptTouchEvent(true);
            float r = Ui.dp(11), t = 1 - (e.getY() - r) / (getHeight() - 2 * r); int n = Math.round(Math.max(0, Math.min(1, t)) * max);
            if (n != v) set.accept(n);
            return true;
        }
    }

    // ---------- Siklus hidup ----------

    private long mapDrawn;

    private final Runnable tick = new Runnable() {
        @Override public void run() { paintRec(); nearby(); if (tab != 0 && warm != null && !hunting()) warm(false); if (recView == null) { gpsLine(); if (Double.isNaN(lastLat)) coarse(); } if (onbStep == 4 && onbPaint != null) onbPaint.run(); if (builderMap != null) builderMap.run(); h.postDelayed(this, 1000); }
    };

    @Override protected void onResume() {
        super.onResume();
        shown = true; Update.front = true;
        RunService.listener = () -> {
            if (opening && RunService.live != null && recView == null) { closeSheet(); openRec(true); gpsLine(); }
            paintRec();
        };
        MapStore.get(this).listener = () -> {
            long n = RunService.now();
            if (MapStore.get(this).left == 0 || n - mapDrawn > 2500) { mapDrawn = n; MapView.refresh(); }
            if (homeMap != null && homeMap.follow && !Double.isNaN(lastLat)) homeMap.dot(lastLat, lastLon, lastAcc);
            mapLine();
            if (builderMap != null) builderMap.run();
        };
        MusicService.listener = () -> { paintSong(); paintVol(); yt.changed(); if (songList != null) songList.notifyDataSetChanged(); };
        DownloadService.listener = () -> {
            for (Map.Entry<TextView, String> e : dlBtns.entrySet()) if (e.getKey() != null) paintDl(e.getKey(), e.getValue());
            if (tab == 2 && musicMode < 2 && sheet == null && !DownloadService.running()) go(2);
        };
        for (Map.Entry<TextView, String> e : dlBtns.entrySet()) if (e.getKey() != null) paintDl(e.getKey(), e.getValue());
        if (tabs != null) {
            if (tab == 2) go(2);
            yt.changed();
            if (overlayAsked) { overlayAsked = false; go(tab); }
            syncRun();
            warm(wantWarm(tab)); coarse(); sky(true); netWatch(true);
            asked();
            if (onbPaint != null) onbPaint.run();
        }
        h.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        shown = false; Update.front = false;
        if (!Double.isNaN(lastLat)) seen(lastLat, lastLon);
        h.removeCallbacks(tick);
        warm(false); sky(false); netWatch(false); nearby();
        MapStore.get(this).listener = null; Beat.stop = true; if (fly != null) fly.pause(); Widget.paint(this); MusicWidget.paint(this); if (MusicService.live != null) MusicService.live.wipe();
        RunService.listener = null; MusicService.listener = null; DownloadService.listener = null;
        if (test != null) { test.close(); test = null; }
        if (RunService.live != null) RunService.live.appVisible(false);
    }

    @Override protected void onDestroy() {
        yt.close(); netPool.shutdownNow(); roads.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (tour != null) tour.back();
        else if (sheet != null) { Runnable b = sheetBack; closeSheet(); if (b != null) b.run(); }
        else if (lockView != null) return;
        else if (fly != null) fly.close();
        else if (share != null) share.close();
        else if (yt.back()) return;
        else if (recView == null && tab == 2 && musicMode == 1) { musicMode = 0; go(2); }
        else if (onbView != null && recView == null) { if (onbStep > 0) onboard(onbStep - 1, -1); else super.onBackPressed(); }
        else if (bigMap != null) { root.removeView(bigMap); bigMap = null; builderMap = null; }
        else if (detail != null && leave != null && leave.getAsBoolean()) message("Buang rute ini?", "Rute yang sudah kamu gambar belum disimpan.", "Lanjut menggambar", () -> { }, "Buang rute", () -> { leave = null; closeDetail(); });
        else if (detail != null) closeDetail();
        else if (recView != null) closeRec();
        else if (tab != 0) go(0);
        else super.onBackPressed();
    }
}
