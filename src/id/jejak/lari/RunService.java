package id.jejak.lari;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;

/** Pencatat lari. Foreground service supaya GPS tetap jalan saat layar mati. */
public final class RunService extends Service implements LocationListener, android.hardware.SensorEventListener {
    static RunService live;
    /** Dipanggil saat status atau titik berubah. */
    static Runnable listener;

    RunEngine eng = new RunEngine();
    long id;
    double target;
    /** Latihan interval, null kalau lari biasa. */
    Interval iv;
    private int ivPhase = -2;
    private Coach guard;
    final Tempo.Steps steps = new Tempo.Steps();
    private long stepsFrom;                    // waktu bergerak saat sensor langkah mulai (lari yang dipulihkan)
    double[] way;                              // rute yang diikuti
    String wayName;
    private int offWay;
    private boolean saidOff, nearWay;
    java.util.List<RunEngine.Pt> ghost;
    String ghostName;
    boolean saver;
    int batt = 100;
    private long countEnd;
    private boolean saidHalf;
    private final Runnable goNow = this::go;
    private PowerManager.WakeLock lock;
    private LocationManager lm;
    private Voice voice;
    private Island island;
    private SharedPreferences pref;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int saidKm;
    private boolean saidTarget, saidBatt, visible = true, gpsOn;
    private long lastSave;

    static void begin(Context c, double target, String iv, boolean plan, long resumeId) {
        c.startForegroundService(new Intent(c, RunService.class).setAction("start").putExtra("target", target).putExtra("iv", iv).putExtra("plan", plan).putExtra("resume", resumeId));
    }

    static long now() { return SystemClock.elapsedRealtime(); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? "" : String.valueOf(i.getAction());
        if (a.equals("start") && live == null) start(i.getDoubleExtra("target", 0), i.getStringExtra("iv"), i.getBooleanExtra("plan", false), i.getLongExtra("resume", -1));
        else if (a.equals("toggle") && live != null) toggle();
        else if (live == null) stopSelf();
        // Android melarang service lokasi hidup lagi sendiri dari latar. Lari yang terputus dipulihkan saat aplikasi dibuka.
        return START_NOT_STICKY;
    }

    private void start(double t, String ivText, boolean plan, long resume) {
        pref = Ui.pref(this);
        NotificationChannel ch = new NotificationChannel("lari", "Lari berjalan", NotificationManager.IMPORTANCE_LOW);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        Db db = Db.get(this);
        target = t; iv = Interval.parse(ivText);
        if (resume >= 0) {
            Db.Run r = db.run(resume);
            id = resume; target = db.target(resume); iv = Interval.parse(db.interval(resume));
            eng.restore(db.points(resume), r == null ? 0 : r.moving);
            if (r != null && r.dist > eng.dist) { eng.byStep = r.dist - eng.dist; eng.dist = r.dist; while (eng.dist >= (eng.kmMarks.size() + 1) * 1000.0) eng.kmMarks.add(r.moving); }
            stored = eng.pts.size(); eng.resume(now()); stepsFrom = eng.moving(now());
            if (iv != null) ivPhase = iv.phase(eng.moving(now()));
            saidKm = eng.kmMarks.size();
            saidTarget = target > 0 && eng.dist >= target;
            saidHalf = target > 0 && eng.dist >= target / 2;
        } else {
            id = db.begin(System.currentTimeMillis(), t, battery(), iv == null ? null : iv.toString());
            db.extra(id, 0, "", pref.getLong("shoe", 0));
            pref.edit().putLong("planRun", plan ? id : -1).apply();
            if (pref.getBoolean("count", true)) countEnd = now() + 3000; else eng.start(now());
        }
        if (iv == null) {
            if (pref.getBoolean("guard", false)) guard = new Coach(pref.getInt("guardPace", 390));
            loadGhost(db);
        }
        Db.Way w = db.way(pref.getLong("way", 0));
        if (w != null) { way = w.ll; wayName = w.name; }
        batt = battery();
        eng.autoPause = auto();
        startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        lm = getSystemService(LocationManager.class);
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jejak:lari");
        lock.setReferenceCounted(false);
        voice = new Voice(this);
        live = this;
        gps(true);
        Prep.handOff(); // GPS lari sudah menyala, jadi pencarian yang sudah jalan tidak terputus
        if (checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            android.hardware.SensorManager sm = getSystemService(android.hardware.SensorManager.class);
            android.hardware.Sensor sd = sm.getDefaultSensor(android.hardware.Sensor.TYPE_STEP_DETECTOR);
            hasStep = sd != null;
            if (sd != null) sm.registerListener(this, sd, android.hardware.SensorManager.SENSOR_DELAY_NORMAL, 0);
        }
        if (hasStep && pref.getBoolean("arah", true)) {
            android.hardware.SensorManager sm = getSystemService(android.hardware.SensorManager.class);
            android.hardware.Sensor rv = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR); // tanpa kompas, jadi tidak terganggu besi dan kabel
            if (rv != null) { heading = new Heading(); sm.registerListener(this, rv, 100000, 0); }
        }
        h.post(tick);
        if (countEnd > 0) h.postDelayed(goNow, countEnd - now());
        if (resume < 0) music();
        changed();
    }

    private Heading heading;                   // arah gerak dari giroskop, null kalau HP tidak punya sensornya
    private int stored;                        // titik yang sudah masuk database
    private boolean fusedOn;
    /** Lokasi gabungan hanya dinyalakan saat GPS hilang: saat GPS bagus, titik GPS murni dan kecepatan Doppler-nya lebih tepat. */
    private final LocationListener fused = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (!l.hasAccuracy() || now() - l.getElapsedRealtimeNanos() / 1000000 > 5000) return;
            eng.hint(l.getLatitude(), l.getLongitude(), l.getAccuracy(), now(), System.currentTimeMillis()); store();
        }
        @Override public void onProviderDisabled(String p) { }
        @Override public void onProviderEnabled(String p) { }
    };

    private void fused(boolean on) {
        if (on == fusedOn) return;
        try {
            if (!on) lm.removeUpdates(fused);
            else if (!lm.hasProvider(LocationManager.FUSED_PROVIDER)) return;
            else lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 5000, 0, fused, Looper.getMainLooper());
            fusedOn = on;
        } catch (SecurityException e) { fusedOn = false; }
    }

    /** Simpan titik baru, termasuk titik perkiraan dan yang digeser setelah GPS kembali. */
    private void store() {
        Db db = Db.get(this); boolean any = stored < eng.pts.size();
        if (eng.bent != null) { int b = Math.min(eng.bent[1] + 1, stored); if (eng.bent[0] < b) db.bend(id, eng.pts.subList(eng.bent[0], b)); eng.bent = null; any = true; }
        while (stored < eng.pts.size()) db.point(id, eng.pts.get(stored++));
        if (any && listener != null) listener.run();
    }

    boolean hasStep;                           // sensor langkah ada dan boleh dipakai
    private int calN;
    private double calD;
    private boolean calRun;

    @Override public void onSensorChanged(android.hardware.SensorEvent e) {
        if (e.sensor.getType() == android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR) { heading.turn(e.values[0], e.values[1], e.values[2], e.values[3], e.timestamp / 1000000); return; }
        if (eng.state != RunEngine.RUNNING) return;
        long n = now(); steps.add(e.timestamp / 1000000);
        boolean run = steps.spm(n) >= 130;
        eng.step(stride(run), n, heading == null ? Double.NaN : heading.now(n), System.currentTimeMillis()); store();
        if (eng.stepping()) { if (eng.kmMarks.size() > saidKm || target > 0 && !saidTarget) milestones(); calN = 0; return; }
        // Selama GPS bagus, ukur panjang langkahmu yang sebenarnya untuk dipakai saat GPS hilang.
        if (calN == 0 || run != calRun) { calN = 0; calRun = run; calD = eng.dist; }
        if (++calN < 150) return;
        double m = (eng.dist - calD) / calN; calN = 0;
        if (m >= 0.35 && m <= 1.9) pref.edit().putFloat(run ? "strideRun" : "strideWalk", (float) (stride(run) * 0.6 + m * 0.4)).apply();
    }

    /** Panjang satu langkah, meter. Nilai awal untuk orang dewasa rata-rata sampai GPS pernah mengukurnya. */
    private double stride(boolean run) { return pref.getFloat(run ? "strideRun" : "strideWalk", run ? 0.95f : 0.7f); }

    /** Pace sekarang: dari GPS, atau dari irama langkah kalau GPS hilang. */
    double paceNow(long n) {
        if (!eng.stepping()) return eng.livePace(n);
        int s = spm(); return s == 0 ? -1 : 60000 / (s * stride(s >= 130));
    }
    @Override public void onAccuracyChanged(android.hardware.Sensor s, int a) { }

    int spm() { return eng.state == RunEngine.RUNNING ? steps.spm(now()) : 0; }

    /** Irama lagu yang dicari: langkahmu saat ini. Saat interval, cepat untuk lari dan pelan untuk jalan. */
    private double rhythm() {
        if (!pref.getBoolean("rhythm", true)) return 0;
        int p = iv == null ? -1 : iv.phase(eng.moving(now())), s = spm();
        if (p >= 0 && !Interval.isRun(p)) return 105;
        return s >= 130 ? s : p >= 0 ? 165 : 0;
    }

    /** Beri tahu sekali kalau keluar jauh dari rute, dan sekali lagi saat kembali. */
    private void wayStep(RunEngine.Pt p) {
        if (way == null) return;
        double d = Route.away(way, p.lat, p.lon);
        if (d < 40) { if (saidOff) { saidOff = false; say("Kembali ke rute"); } nearWay = true; offWay = 0; }
        else if (d <= 70) offWay = 0;
        else if (nearWay && !saidOff && ++offWay >= 4) { saidOff = true; voice.buzz(0, 300, 150, 300); say("Kamu keluar dari rute"); }
    }

    long countLeft() { return eng.state == RunEngine.IDLE && countEnd > 0 ? Math.max(1, countEnd - now()) : 0; }

    /** Akhir hitung mundur, atau dilewati dengan ketukan. */
    void go() {
        if (eng.state != RunEngine.IDLE) return;
        h.removeCallbacks(goNow);
        countEnd = 0;
        eng.start(now());
        voice.buzz(0, 350);
        if (iv == null) say("Mulai");
        changed();
    }

    /** Lawan: 0 mati, -1 lari tercepat yang jaraknya cukup, selain itu id lari pilihan. */
    private void loadGhost(Db db) {
        long g = pref.getLong("ghost", 0);
        if (g == 0) return;
        Db.Run r = g > 0 ? db.run(g) : autoGhost(db.runs(), target);
        if (r == null || r.id == id) return;
        java.util.List<RunEngine.Pt> g2 = db.points(r.id);
        if (g2.isEmpty()) return;
        ghost = g2;
        ghostName = Fmt.date(r.started, "d MMM");
    }

    static Db.Run autoGhost(java.util.List<Db.Run> runs, double target) {
        Db.Run b = null;
        for (Db.Run r : runs) if (r.dist >= Math.max(1000, target) && (b == null || r.moving / r.dist < b.moving / b.dist)) b = r;
        return b;
    }

    /** Nyalakan musik saat mulai, kecuali aplikasi lain sedang memutar. */
    private void music() {
        if (!pref.getBoolean("autoplay", true)) return;
        if (pref.getBoolean("autoOnline", false) && MusicService.live == null && !MusicService.otherPlaying(this)) {
            java.util.List<MusicService.Song> f = Db.get(this).ytFavs();
            if (!f.isEmpty()) try { MusicService.begin(this, f, 0, true); return; } catch (IllegalStateException e) { android.util.Log.w("jejak", "musik", e); }
        }
        if (MusicService.live == null && checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        if (MusicService.live != null) { if (!MusicService.live.playing()) MusicService.live.toggle(); return; }
        if (MusicService.otherPlaying(this)) return;
        java.util.List<MusicService.Song> l = MusicService.library(this);
        if (l.isEmpty()) return;
        try { MusicService.begin(this, l, 0, true); } catch (IllegalStateException e) { android.util.Log.w("jejak", "musik", e); }
    }

    void saver(boolean on) { saver = on; if (gpsOn) { gps(false); gps(true); } changed(); }

    /** Saat interval, hitungan fase harus jalan terus, jadi jeda otomatis dimatikan. */
    private boolean auto() { return iv == null && pref.getBoolean("auto", true); }

    private void gps(boolean on) {
        if (on == gpsOn) return;
        gpsOn = on;
        try {
            if (on) { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, saver ? 5000 : 1000, 0, this, Looper.getMainLooper()); lock.acquire(12 * 3600 * 1000L); }
            else { lm.removeUpdates(this); if (lock.isHeld()) lock.release(); }
        } catch (SecurityException e) { gpsOn = false; }
    }

    private int battery() {
        Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); // siaran tersimpan, tidak perlu receiver
        return i == null ? 100 : i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
    }

    boolean gpsLost() { return eng.lastFixAt < 0 || now() - eng.lastFixAt > (saver ? 20000 : 10000); }

    boolean gpsDisabled() { return !lm.isProviderEnabled(LocationManager.GPS_PROVIDER); }

    @Override public void onLocationChanged(Location l) {
        int before = eng.state;
        if (heading != null && l.hasBearing() && l.hasSpeed() && l.getAccuracy() <= 15) heading.course(l.getBearing(), l.getSpeed(), l.getElapsedRealtimeNanos() / 1000000);
        RunEngine.Pt p = eng.onFix(l.getLatitude(), l.getLongitude(), l.hasAltitude() ? l.getAltitude() : Double.NaN,
                l.hasAccuracy() ? l.getAccuracy() : 10, l.hasSpeed() ? l.getSpeed() : Float.NaN, l.getTime(), l.getElapsedRealtimeNanos() / 1000000);
        store();
        if (p != null) { milestones(); wayStep(p); }
        if (before != eng.state) say(eng.state == RunEngine.AUTO ? "Dijeda otomatis" : "Lanjut");
        if (p != null || before != eng.state) changed();
    }

    @Override public void onProviderEnabled(String p) { changed(); }
    @Override public void onProviderDisabled(String p) { voice.buzz(0, 300, 200, 300); say("GPS mati"); changed(); }

    private void milestones() {
        if (eng.kmMarks.size() > saidKm) {
            saidKm = eng.kmMarks.size();
            voice.buzz(0, 250);
            say(saidKm + " kilometer. Waktu " + Fmt.spokenTime(eng.kmMarks.get(saidKm - 1)) + ". Pace kilometer ini "
                    + Fmt.spokenTime(Math.round(eng.splitSec(saidKm - 1)) * 1000L) + "."
                    + (lead() == null ? "" : " Kamu " + Coach.leadText(lead()) + " dari lawan."));
        }
        if (target > 0 && !saidHalf && eng.dist >= target / 2) {
            saidHalf = true;
            if (pref.getBoolean("half", true)) { voice.buzz(0, 200, 120, 200); say("Separuh jarak. Putar balik sekarang kalau mau selesai di titik awal."); }
        }
        if (target > 0 && !saidTarget && eng.dist >= target) {
            saidTarget = true;
            voice.buzz(0, 200, 120, 200, 120, 400);
            say("Target " + Fmt.km1(target).replace(",0", "") + " kilometer tercapai.");
        }
    }

    private void say(String s) { if (pref.getBoolean("voice", true)) voice.say(s); }

    Integer lead() { return Coach.lead(ghost, eng.pts); }

    void toggle() {
        if (eng.state == RunEngine.IDLE) { go(); return; }
        if (eng.state == RunEngine.PAUSED) { eng.autoPause = auto(); eng.resume(now()); gps(true); }
        else { eng.pause(now()); gps(false); }
        Db.get(this).moving(id, eng.moving(now()), eng.dist);
        changed();
    }

    /** @return id lari tersimpan, atau -1 kalau terlalu pendek dan dibuang. */
    long finish() {
        if (eng.state != RunEngine.PAUSED) eng.pause(now());
        boolean keep = eng.dist >= 20;
        if (keep) {
            Db.get(this).finish(id, eng.pts, eng.dist, eng.moving(now()), battery());
            if (steps.total > 100) Db.get(this).spm(id, (int) Math.min(300, Math.round(steps.total * 60000.0 / Math.max(60000, eng.moving(now()) - stepsFrom))));
            Widget.paint(this);
        } else Db.get(this).drop(id);
        stop();
        if (keep) Drive.soon(this);
        return keep ? id : -1;
    }

    private void stop() {
        gps(false); fused(false);
        getSystemService(android.hardware.SensorManager.class).unregisterListener(this);
        if (MusicService.live != null) MusicService.live.rhythm(0, false);
        h.removeCallbacks(tick); h.removeCallbacks(goNow);
        if (island != null) island.hide();
        live = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (live == this) { Db.get(this).moving(id, eng.moving(now()), eng.dist); stop(); }
        if (voice != null) voice.close();
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        private String last = "";
        @Override public void run() {
            long n = now();
            if (n - lastSave > 15000) {
                lastSave = n;
                Db.get(RunService.this).moving(id, eng.moving(n), eng.dist);
                batt = battery();
                if (!saidBatt && battery() <= 15) { saidBatt = true; voice.buzz(0, 200, 100, 200); say("Baterai tinggal " + battery() + " persen"); }
            }
            fused(gpsOn && eng.state == RunEngine.RUNNING && gpsLost());
            intervalStep(n);
            if (guard != null && eng.state == RunEngine.RUNNING) {
                double pc = eng.currentPace(n);
                int g = guard.step(eng.moving(n), pc);
                if (g != 0) { voice.buzz(0, 150, 100, 150); say((g > 0 ? "Terlalu cepat. Pace " : "Terlalu lambat. Pace ") + Fmt.spokenTime(Math.round(pc) * 1000L) + ", target " + Fmt.spokenTime(guard.target * 1000L)); }
            }
            if (MusicService.live != null) MusicService.live.rhythm(rhythm(), false);
            if (!status().equals(last)) { last = status(); changed(); }
            else if (island != null) island.update();
            h.postDelayed(this, 1000);
        }
    };

    private void intervalStep(long n) {
        if (iv == null || eng.state != RunEngine.RUNNING || voice.status == Voice.LOADING) return;
        int p = iv.phase(eng.moving(n));
        if (p == ivPhase) return;
        ivPhase = p;
        if (p >= 0 && MusicService.live != null) MusicService.live.rhythm(rhythm(), true);
        if (p < 0) { voice.buzz(0, 200, 120, 200, 120, 500); 
            if (pref.getLong("planRun", -1) == id) {
                int done = Math.min(Plan.TOTAL, pref.getInt("planDone", 0) + 1);
                pref.edit().putInt("planDone", done).putString("planLast", Reminder.today()).putLong("planRun", -1).apply();
                Reminder.schedule(this);
                say(done == Plan.TOTAL ? "Rencana 5 kilometer selesai. Hebat." : "Latihan hari ini selesai. Bagus.");
            } else say("Interval selesai. Bagus.");
        }
        else if (Interval.isRun(p)) {
            voice.buzz(0, 180, 100, 180);
            say((Interval.rep(p) == iv.reps ? "Terakhir. " : "") + "Lari, " + Fmt.spokenTime(iv.left(eng.moving(n))));
        } else { voice.buzz(0, 500); say("Jalan, " + Fmt.spokenTime(iv.left(eng.moving(n)))); }
        if (island != null) island.update();
    }

    /** "Lari 1:24" untuk island, null kalau bukan interval atau sudah selesai. */
    String phaseText() {
        long m = eng.moving(now());
        int p = iv == null ? -1 : iv.phase(m);
        return p < 0 ? null : (Interval.isRun(p) ? "Lari " : "Jalan ") + Fmt.time(iv.left(m) + 999);
    }

    private void changed() {
        if (live == this) getSystemService(NotificationManager.class).notify(1, note());
        if (island != null) island.update();
        if (listener != null) listener.run();
    }

    /** Island hanya muncul di atas aplikasi lain, bukan di dalam aplikasi ini. */
    void appVisible(boolean on) { visible = on; refreshIsland(); }

    void refreshIsland() {
        boolean want = !visible && pref.getBoolean("island", true) && android.provider.Settings.canDrawOverlays(this);
        if (want) { if (island == null) island = new Island(this); island.show(); }
        else if (island != null) island.hide();
    }

    String status() {
        return eng.state == RunEngine.IDLE ? "Bersiap" : eng.state == RunEngine.PAUSED ? "Dijeda" : eng.state == RunEngine.AUTO ? "Dijeda otomatis"
                : lm != null && gpsDisabled() ? "GPS mati" : gpsLost() ? (eng.stepping() ? "Jarak dari langkah" : "Mencari GPS") : "Berjalan";
    }

    private Notification note() {
        boolean run = eng.state == RunEngine.RUNNING;
        long n = now();
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent tog = PendingIntent.getService(this, 1, new Intent(this, RunService.class).setAction("toggle"), PendingIntent.FLAG_IMMUTABLE);
        String st = status(), avg = "Rata-rata " + Fmt.pace(eng.avgPace(n)) + " /km";
        String text = run ? (st.equals("Berjalan") ? avg : st + ", " + avg.toLowerCase(Fmt.ID)) : st + ", " + Fmt.time(eng.moving(n));
        return new Notification.Builder(this, "lari").setSmallIcon(R.drawable.ic_run).setColor(Ui.AC)
                .setContentTitle(Fmt.km(eng.dist) + " km").setContentText(text).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_WORKOUT)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setShowWhen(run).setUsesChronometer(run).setWhen(System.currentTimeMillis() - eng.moving(n))
                .addAction(new Notification.Action.Builder(null, eng.state == RunEngine.PAUSED ? "Lanjut" : "Jeda", tog).build()).build();
    }
}
