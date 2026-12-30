package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.os.SystemClock;

final class Reminder {
  static final String RECHECK = "cn.local.zhaoxi.RECHECK", DISMISS = "cn.local.zhaoxi.DISMISS";
  static final String CHANNEL = "check_v1", KEY = "pending_review";
  static final int ID = 82;

  static void clear(Context c) {
    Store.prefs(c).edit().remove(KEY).apply();
    c.getSystemService(AlarmManager.class).cancel(Alarm.intent(c, RECHECK, 0));
    c.getSystemService(NotificationManager.class).cancel(ID);
  }

  static boolean handle(Context c, String action, long token) {
    if (!RECHECK.equals(action) && !DISMISS.equals(action)) return false;
    SharedPreferences p = Store.prefs(c);
    if (token == 0 || token != p.getLong(KEY, 0)) return true;
    clear(c);
    if (RECHECK.equals(action) && p.getBoolean("on", false) && p.getBoolean("remind", true)) {
      String detail = "如已完成可忽略，请以钉钉里的上下班记录为准";
      Store.record(c, "再次提醒 · 请核对考勤记录");
      post(c, "请核对本次打卡", detail, 0);
    }
    return true;
  }

  static void show(Context c, long token, String title, String detail, boolean scheduled) {
    NotificationManager manager = c.getSystemService(NotificationManager.class);
    manager.cancel(Store.NOTICE);
    Store.record(c, title + " · " + detail);
    SharedPreferences p = Store.prefs(c);
    boolean repeat = scheduled && p.getBoolean("on", false) && p.getBoolean("remind", true);
    if (repeat) {
      p.edit().putLong(KEY, token).apply();
      AlarmManager am = c.getSystemService(AlarmManager.class);
      long when = SystemClock.elapsedRealtime() + 120000;
      PendingIntent pending = Alarm.intent(c, RECHECK, token);
      try {
        if (!Alarm.exact(c))
          am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, when, pending);
        else am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, when, pending);
      } catch (SecurityException denied) {
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, when, pending);
      }
    }
    post(c, title, detail, repeat ? token : 0);
  }

  static void post(Context c, String title, String detail, long token) {
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    NotificationChannel channel =
        new NotificationChannel(CHANNEL, "考勤核对与本人验证", NotificationManager.IMPORTANCE_HIGH);
    channel.enableVibration(true);
    channel.setVibrationPattern(new long[] {0, 350, 180, 350});
    nm.createNotificationChannel(channel);
    Notification.Builder n =
        new Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.small)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(new Notification.BigTextStyle().bigText(detail))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(Store.main(c))
            .setAutoCancel(true);
    if (token != 0) {
      PendingIntent dismiss =
          PendingIntent.getBroadcast(
              c,
              2,
              new Intent(c, Alarm.class)
                  .setAction(DISMISS)
                  .setIdentifier(Long.toString(token))
                  .putExtra("at", token),
              PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      n.addAction(new Notification.Action.Builder(null, "已核对，不再提醒", dismiss).build());
    }
    try {
      nm.notify(token != 0 ? ID : Store.NOTICE, n.build());
    } catch (SecurityException ignored) {
      /* The execution log is still available. */
    }
  }
}
