package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.os.*;
import java.time.*;

public final class Alarm extends BroadcastReceiver {
  static final String RUN = "cn.local.zhaoxi.RUN",
      TIMEOUT = "cn.local.zhaoxi.TIMEOUT",
      CANCEL = "cn.local.zhaoxi.CANCEL";
  static final int NORMAL = 0, TEST = 1, TEACH = 2;
  static PowerManager.WakeLock cpu;

  static PendingIntent intent(Context c, String action, long value) {
    return PendingIntent.getBroadcast(
        c,
        1,
        new Intent(c, Alarm.class).setAction(action).putExtra("at", value),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  static boolean exact(Context c) {
    return Build.VERSION.SDK_INT < 31
        || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
  }

  static void schedule(Context c) {
    AlarmManager am = c.getSystemService(AlarmManager.class);
    SharedPreferences p = Store.prefs(c);
    long now = System.currentTimeMillis();
    Plan a = Store.load(c);
    Plan.Slot next = a.next(now, ZoneId.systemDefault(), Store.done(c));
    am.cancel(intent(c, RUN, 0));
    p.edit().remove("next").remove("open").apply();
    if (next == null || !exact(c)) return;
    try {
      am.setAlarmClock(
          new AlarmManager.AlarmClockInfo(Math.max(next.open, now + 100), Store.main(c)),
          intent(c, RUN, next.target));
      p.edit().putLong("next", next.target).putLong("open", next.open).commit();
    } catch (SecurityException e) {
      Store.report(c, "未能安排闹钟", "请允许闹钟和提醒权限");
    }
  }

  @Override
  public void onReceive(Context c, Intent in) {
    String action = in.getAction();
    long stamp = in.getLongExtra("at", 0);
    SharedPreferences p = Store.prefs(c);
    long now = System.currentTimeMillis();
    if (CANCEL.equals(action)) {
      cancel(c, "手动停止");
      return;
    }
    if (TIMEOUT.equals(action)) {
      if (stamp != 0 && p.getLong("run", 0) == stamp) cancel(c, "执行超时，请检查后台弹出权限和签到记录");
      return;
    }
    if (!RUN.equals(action)) {
      if (Intent.ACTION_BOOT_COMPLETED.equals(action)
          || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
          || Intent.ACTION_TIME_CHANGED.equals(action)
          || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
        if (p.getLong("run", 0) != 0) cancel(c, "系统时间变化或设备重启，本次中止");
      }
      schedule(c);
      return;
    }
    Plan a = Store.load(c);
    if (!a.enabled || a.validate() != null || stamp == 0 || stamp != p.getLong("next", 0)) return;
    ZoneId zone = ZoneId.systemDefault();
    LocalDate d = Instant.ofEpochMilli(stamp).atZone(zone).toLocalDate();
    for (int i = 0; i < 2; i++) {
      Plan.Slot s = a.slot(d, i, zone);
      if (!a.active[i] || stamp != s.target || !a.selected(d) || now < s.open) continue;
      if (!Store.consume(c, s.id)) return;
      schedule(c);
      if (!s.validAt(now)) Store.report(c, "时段已过", "系统延迟，未补签");
      else begin(c, NORMAL, s.target, s.end);
      return;
    }
    schedule(c);
  }

  static void begin(Context c, int mode, long target, long until) {
    SharedPreferences p = Store.prefs(c);
    long token = System.currentTimeMillis();
    if (p.getLong("run", 0) != 0) {
      if (p.getLong("until", 0) > token) {
        Store.record(c, "已有任务运行，本次跳过");
        return;
      }
      cancel(c, "上一任务已过期");
    }
    if (!Store.installed(c)) {
      Store.report(c, "无法启动", "没有找到钉钉");
      return;
    }
    if (DingService.live == null) {
      Store.report(c, "无法启动", "请开启朝夕打卡的无障碍服务");
      return;
    }
    until = Math.min(until, token + (mode == TEACH ? 130000 : 95000));
    if (until <= token) {
      Store.report(c, "时段已过", "未开始操作");
      return;
    }
    p.edit()
        .putLong("run", token)
        .putLong("until", until)
        .putLong("target", target)
        .putInt("mode", mode)
        .commit();
    Store.notify(
        c, mode == NORMAL ? "正在执行计划" : mode == TEACH ? "校准按钮" : "试跑路线", "点「停止任务」可取消后续操作", true);
    PowerManager pm = c.getSystemService(PowerManager.class);
    cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zhaoxi:run");
    cpu.acquire(140000);
    try {
      c.getSystemService(AlarmManager.class)
          .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until + 2000, intent(c, TIMEOUT, token));
      DingService.live.wake(token);
    } catch (RuntimeException e) {
      finish(c, token, "未能唤醒", "请检查后台弹出界面和锁屏显示权限");
    }
  }

  // Allow result collection and navigation to finish near the end of a slot.
  // The original submission deadline lives separately in DingService and is never moved.
  static void reserveCleanup(Context c, long token, long until) {
    SharedPreferences p = Store.prefs(c);
    if (p.getLong("run", 0) != token || until <= p.getLong("until", 0)) return;
    p.edit().putLong("until", until).apply();
    c.getSystemService(AlarmManager.class)
        .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until + 2000, intent(c, TIMEOUT, token));
  }

  static void cancel(Context c, String why) {
    long token = Store.prefs(c).getLong("run", 0);
    if (token != 0) finish(c, token, "任务已停止", why);
  }

  static void finish(Context c, long token, String title, String info) {
    if (token == 0 || Store.prefs(c).getLong("run", 0) != token) return;
    Store.prefs(c).edit().remove("run").remove("until").commit();
    if (DingService.live != null) DingService.live.clear();
    c.getSystemService(AlarmManager.class).cancel(intent(c, TIMEOUT, 0));
    if (cpu != null && cpu.isHeld()) cpu.release();
    cpu = null;
    Store.report(c, title, info);
  }
}
