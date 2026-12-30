package cn.local.zhaoxi;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w393dp-h851dp")
public class Android11Test {
  Context c;

  @Before
  public void clean() {
    c = RuntimeEnvironment.getApplication();
    Store.prefs(c).edit().clear().commit();
  }

  TextView find(View view, String text) {
    if (view instanceof TextView && text.contentEquals(((TextView) view).getText()))
      return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        TextView match = find(g.getChildAt(i), text);
        if (match != null) return match;
      }
    }
    return null;
  }

  @Test
  public void setupAndEditCalendar() {
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity m = ctrl.get();
      assertNotNull(find(m.root, "暂无执行计划"));
      assertNull(find(m.root, "开启计划"));
      find(m.screen, "设置").performClick();
      assertNotNull(find(m.root, "08:00"));
      assertNotNull(find(m.root, "18:00"));
      assertFalse(m.a.enabled);
      assertFalse(Vault.enabled(m));
      find(m.root, "编辑日期  ›").performClick();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      View root = dialog.getWindow().getDecorView();
      find(root, "全选").performClick();
      for (int i = 1; i <= 8; i++) find(root, String.valueOf(i)).performClick();
      assertNotNull(find(root, "按月重复  ·  9–31 日"));
      dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertEquals("9–31 日", Plan.days(Store.load(m).mask(1)));
      assertFalse(Store.load(m).enabled);
      find(m.root, "5 分钟内随机").performClick();
      assertTrue(Store.load(m).random[0]);
      assertFalse(Store.load(m).random[1]);
      find(m.screen, "‹ 首页").performClick();
      assertNotNull(find(m.root, "执行记录"));
      find(m.screen, "设置").performClick();
      assertTrue(((CheckBox) find(m.root, "5 分钟内随机")).isChecked());
      assertNotNull(find(m.root, "每月 9–31 日"));
    }
  }

  @Test
  public void homeOnlyShowsPlanControlsAndHistory() {
    ready();
    Store.record(c, "记录一");
    Store.record(c, "记录二");
    Store.record(c, "记录三");
    Store.record(c, "记录四");
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity m = ctrl.get();
      String[] settings = {
        "执行日期", "08:00", "18:00", "5 分钟内随机", "改时间", "考勤助手", "进入考勤页", "未确认时再提醒", "试跑考勤流程", "手机设置",
        "无障碍服务", "锁屏密码", "检查更新", "使用说明"
      };
      for (String label : settings) assertNull(label, find(m.screen, label));
      assertNull(find(m.screen, "记录一"));
      assertNotNull(find(m.screen, "记录四"));
      assertNotNull(find(m.screen, "全部记录  ›"));
      assertNotNull(find(m.screen, "暂停计划"));
      find(m.screen, "设置").performClick();
      for (String label : settings) assertNotNull(label, find(m.screen, label));
      assertNull(find(m.screen, "执行记录"));
      for (String old : new String[] {"群签到", "目标群", "签到按钮", "校准  ›"})
        assertNull(find(m.screen, old));
      assertNull(find(m.screen, "暂停计划"));
      m.onBackPressed();
      for (String label : settings) assertNull(label, find(m.screen, label));
      find(m.screen, "暂停计划").performClick();
      assertFalse(Store.load(m).enabled);
      m.render();
      assertNotNull(find(m.screen, "开启计划"));
    }
  }

  @Test
  public void settingsSurviveRefreshPermissionsAndRecreation() {
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity m = ctrl.get();
      find(m.screen, "设置").performClick();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
      m.scroll.scrollTo(0, m.dp(220));
      assertEquals(m.dp(220), m.scroll.getScrollY());
      Store.record(c, "状态更新");
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
      ctrl.pause().resume();
      assertEquals(m.dp(220), m.scroll.getScrollY());
      assertNotNull(find(m.screen, "无障碍服务"));
      ctrl.recreate();
      m = ctrl.get();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
      assertEquals(m.dp(220), m.scroll.getScrollY());
      assertNotNull(find(m.screen, "编辑日期  ›"));
      find(m.screen, "‹ 首页").performClick();
      assertEquals(0, m.scroll.getScrollY());
      assertNotNull(find(m.screen, "状态更新"));
      assertNull(find(m.screen, "无障碍服务"));
    }
  }

  @Test
  public void stoppingCurrentTaskKeepsScheduleEnabled() {
    ready();
    Store.prefs(c)
        .edit()
        .putLong("run", 45L)
        .putLong("until", System.currentTimeMillis() + 90000)
        .commit();
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity m = ctrl.get();
      assertNull(find(m.screen, "暂停计划"));
      find(m.screen, "停止本次任务").performClick();
      assertFalse(Store.prefs(c).contains("run"));
      assertTrue(Store.load(c).enabled);
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
      assertNotNull(find(m.screen, "暂停计划"));
      assertNotNull(find(m.screen, "任务已停止 · 手动停止"));
    }
  }

  Plan ready() {
    Plan p = Store.load(c);
    p.enabled = true;
    p.masks[0] = Plan.valid(0);
    p.random[0] = true;
    Store.save(c, p);
    return p;
  }

  @Test
  public void rebootRestoresTheSameAlarmAndPauseCancels() {
    Plan p = ready();
    Alarm.schedule(c);
    AlarmManager am = c.getSystemService(AlarmManager.class);
    long t = Store.prefs(c).getLong("next", 0);
    assertTrue(t > 0);
    assertNotNull(am.getNextAlarmClock());
    assertEquals(t, am.getNextAlarmClock().getTriggerTime());
    new Alarm().onReceive(c, new Intent(Intent.ACTION_BOOT_COMPLETED));
    assertEquals(t, Store.prefs(c).getLong("next", 0));
    p.enabled = false;
    Store.save(c, p);
    Alarm.schedule(c);
    assertNull(am.getNextAlarmClock());
    assertEquals(0, Store.prefs(c).getLong("next", 0));
  }

  @Test
  public void duplicateOrExpiredBroadcastCannotOpen() {
    Plan p = ready();
    p.active[1] = false;
    Store.save(c, p);
    Plan.Slot old = p.slot(LocalDate.now().minusDays(1), 0, ZoneId.systemDefault());
    Store.prefs(c).edit().putLong("next", old.target).commit();
    Intent i = new Intent(Alarm.RUN).putExtra("at", old.target);
    new Alarm().onReceive(c, i);
    new Alarm().onReceive(c, i);
    assertTrue(Store.done(c).contains(old.id));
    assertEquals(1, Store.done(c).size());
    assertEquals(0, Store.prefs(c).getLong("run", 0));
    assertTrue(Store.prefs(c).getString("log", "").contains("未补打卡"));
  }

  @Test
  public void upgradeRetainsScheduleAndClearsRetiredData() {
    Plan old = ready();
    Store.prefs(c)
        .edit()
        .putBoolean("clock", true)
        .putBoolean("group", true)
        .putString("name", "test")
        .putString("point", "v1")
        .putInt("t0", 475)
        .putInt("m2", 12)
        .apply();
    new Alarm().onReceive(c, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
    Plan p = Store.load(c);
    assertTrue(p.enabled);
    assertTrue(p.enter && p.remind);
    assertEquals(475, p.minutes[0]);
    assertTrue(p.random[0]);
    assertEquals(12, p.mask(2));
    assertEquals(old.seed, p.seed);
    for (String name : new String[] {"name", "point", "group", "clock"})
      assertFalse(Store.prefs(c).contains(name));
    assertNotNull(c.getSystemService(AlarmManager.class).getNextAlarmClock());
  }

  @Test
  public void upgradePausesPlansThatDidNotEnableAttendance() {
    ready();
    Store.prefs(c).edit().putBoolean("clock", false).putBoolean("group", true).apply();
    new Alarm().onReceive(c, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
    assertFalse(Store.load(c).enabled);
    assertNull(c.getSystemService(AlarmManager.class).getNextAlarmClock());
    Plan p = Store.load(c);
    p.enabled = true;
    p.enter = false;
    p.remind = false;
    Store.save(c, p);
    assertTrue(Store.load(c).enabled);
    assertFalse(Store.load(c).enter || Store.load(c).remind);
  }

  @Test
  public void cannotTriggerFromUnplannedBroadcast() {
    ready();
    Alarm.schedule(c);
    new Alarm().onReceive(c, new Intent(Alarm.RUN).putExtra("at", 2L));
    assertTrue(Store.done(c).isEmpty());
    assertFalse(Store.prefs(c).contains("run"));
  }
}
