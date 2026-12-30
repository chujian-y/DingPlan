package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.os.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Store {
  static final String CHANNEL = "result_v1";
  static final int NOTICE = 81;

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("local", Context.MODE_PRIVATE);
  }

  static Plan load(Context c) {
    SharedPreferences p = prefs(c);
    Plan a = new Plan();
    if (!p.contains("seed")) p.edit().putLong("seed", new Random().nextLong()).commit();
    a.seed = p.getLong("seed", 0);
    // A previous plan with only the discontinued task must not opt into attendance.
    if (p.contains("group") || p.contains("clock") || p.contains("name") || p.contains("point")) {
      SharedPreferences.Editor upgrade =
          p.edit().remove("name").remove("point").remove("group").remove("clock");
      if (!p.getBoolean("clock", true)) upgrade.putBoolean("on", false);
      upgrade.apply();
    }
    a.enabled = p.getBoolean("on", false);
    a.enter = p.getBoolean("enter", true);
    a.remind = p.getBoolean("remind", true);
    for (int i = 0; i < 2; i++) {
      a.minutes[i] = p.getInt("t" + i, a.minutes[i]);
      a.active[i] = p.getBoolean("a" + i, true);
      a.random[i] = p.getBoolean("r" + i, false);
    }
    for (int m = 0; m <= 12; m++) a.masks[m] = p.getInt("m" + m, m == 0 ? 0 : -1);
    return a;
  }

  static void save(Context c, Plan a) {
    SharedPreferences p = prefs(c);
    SharedPreferences.Editor e = p.edit();
    e.putBoolean("on", a.enabled).putBoolean("enter", a.enter).putBoolean("remind", a.remind);
    for (int i = 0; i < 2; i++)
      e.putInt("t" + i, a.minutes[i])
          .putBoolean("a" + i, a.active[i])
          .putBoolean("r" + i, a.random[i]);
    for (int m = 0; m <= 12; m++) e.putInt("m" + m, a.masks[m]);
    e.commit();
    if (!a.enabled || !a.remind) Reminder.clear(c);
  }

  static Set<String> done(Context c) {
    return new HashSet<>(prefs(c).getStringSet("done", Collections.emptySet()));
  }

  static boolean consume(Context c, String key) {
    Set<String> set = done(c);
    if (!set.add(key)) return false;
    String first = LocalDate.now().minusDays(7).toString();
    set.removeIf(k -> k.compareTo(first) < 0);
    return prefs(c).edit().putStringSet("done", set).commit();
  }

  static String when(long t, String pattern) {
    return DateTimeFormatter.ofPattern(pattern, Locale.CHINA)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(t));
  }

  static void record(Context c, String text) {
    SharedPreferences p = prefs(c);
    String lines =
        when(System.currentTimeMillis(), "MM-dd HH:mm:ss")
            + "  "
            + text
            + "\n"
            + p.getString("log", "");
    String[] a = lines.split("\n");
    p.edit().putString("log", String.join("\n", Arrays.copyOf(a, Math.min(80, a.length)))).apply();
  }

  static PendingIntent main(Context c) {
    return PendingIntent.getActivity(
        c,
        1,
        new Intent(c, MainActivity.class),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static void notify(Context c, String title, String body, boolean running) {
    NotificationManager manager = c.getSystemService(NotificationManager.class);
    manager.createNotificationChannel(
        new NotificationChannel(CHANNEL, "任务与结果", NotificationManager.IMPORTANCE_DEFAULT));
    Notification.Builder b =
        new Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new Notification.BigTextStyle().bigText(body))
            .setOngoing(running)
            .setAutoCancel(!running)
            .setContentIntent(main(c))
            .setVisibility(Notification.VISIBILITY_PRIVATE);
    if (running)
      b.addAction(
          new Notification.Action.Builder(null, "停止任务", Alarm.intent(c, Alarm.CANCEL, 0)).build());
    try {
      manager.notify(NOTICE, b.build());
    } catch (SecurityException ignored) {
    }
  }

  static void report(Context c, String title, String detail) {
    record(c, title + " · " + detail);
    notify(c, title, detail, false);
  }

  static boolean installed(Context c) {
    return c.getPackageManager().getLaunchIntentForPackage(Plan.PKG) != null;
  }
}
