package id.jejak.lari;

import android.app.*;
import android.content.*;

/** Pengingat hari latihan. Alarm hilang saat HP restart, jadi dipasang lagi setelah menyala. */
public final class Reminder extends BroadcastReceiver {
    static void schedule(Context c) {
        SharedPreferences p = Ui.pref(c);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, Reminder.class).setAction("ingat"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long t = p.getBoolean("planOn", false) && p.getInt("planDone", 0) < Plan.TOTAL ? Plan.next(System.currentTimeMillis(), p.getInt("planDays", Plan.DAYS), p.getInt("planHour", 6)) : -1;
        // Alarm tidak presisi sudah cukup dan lebih hemat baterai.
        if (t < 0) am.cancel(pi); else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
    }

    static String today() { return Fmt.date(System.currentTimeMillis(), "yyyy-MM-dd"); }

    @Override public void onReceive(Context c, Intent i) {
        SharedPreferences p = Ui.pref(c);
        if ("ingat".equals(i.getAction()) && p.getBoolean("planOn", false) && RunService.live == null && !today().equals(p.getString("planLast", ""))) {
            int done = p.getInt("planDone", 0);
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("latihan", "Pengingat latihan", NotificationManager.IMPORTANCE_DEFAULT));
            nm.notify(3, new Notification.Builder(c, "latihan").setSmallIcon(R.drawable.ic_run).setColor(Ui.AC)
                    .setContentTitle("Hari ini jadwal latihan minggu " + Plan.week(done)).setContentText(Plan.text(Plan.session(done))).setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
        }
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) Update.replaced(c);
        Update.schedule(c); Drive.schedule(c);
        schedule(c);
    }
}
