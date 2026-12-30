package cn.local.zhaoxi;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.Rect;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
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
      assertNotNull(find(m.root, "08:00"));
      assertNotNull(find(m.root, "18:00"));
      assertNotNull(find(m.root, "开启计划"));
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
    }
  }

  Plan ready() {
    Plan p = Store.load(c);
    p.enabled = true;
    p.group = false;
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
    assertTrue(Store.prefs(c).getString("log", "").contains("未补签"));
  }

  @Test
  public void calibrationClearsWhenGroupChanges() {
    Plan p = ready();
    Store.prefs(c).edit().putString("point", "x").commit();
    p.name = "另一个群";
    Store.save(c, p);
    assertFalse(Store.prefs(c).contains("point"));
  }

  @Test
  public void cannotTriggerFromUnplannedBroadcast() {
    ready();
    Alarm.schedule(c);
    new Alarm().onReceive(c, new Intent(Alarm.RUN).putExtra("at", 2L));
    assertTrue(Store.done(c).isEmpty());
    assertFalse(Store.prefs(c).contains("run"));
  }

  AccessibilityNodeInfo node(String text, int y) {
    AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
    n.setPackageName(Plan.PKG);
    n.setClassName("android.view.View");
    n.setText(text);
    n.setEnabled(true);
    n.setVisibleToUser(true);
    n.setBoundsInScreen(new Rect(260, y, 820, y + 80));
    return n;
  }

  @Test
  public void recognizeOnlyAppropriateAreas() {
    assertTrue(new Frame(node("运营群 (12)", 100), 1080, 2340).title("运营群"));
    assertFalse(new Frame(node("运营群", 960), 1080, 2340).title("运营群"));
    assertNotNull(new Frame(node("群签到", 2100), 1080, 2340).entry());
    assertNull(new Frame(node("群签到", 420), 1080, 2340).entry());
    assertNotNull(new Frame(node("签到", 1660), 1080, 2340).button());
    assertNull(new Frame(node("签到", 120), 1080, 2340).button());
    AccessibilityNodeInfo other = node("签到", 1660);
    other.setPackageName("other.app");
    assertNull(new Frame(other, 1080, 2340).button());
  }
}
