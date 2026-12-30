package cn.local.zhaoxi;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class AttendanceTest {
  Context c;
  SharedPreferences p;

  @Before
  public void init() {
    c = RuntimeEnvironment.getApplication();
    p = Store.prefs(c);
    p.edit().clear().putBoolean("on", true).commit();
  }

  Frame frame() {
    return new Frame(AccessibilityNodeInfo.obtain(), 1080, 2340);
  }

  void add(Frame f, String s, int y, boolean selected) {
    AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
    n.setPackageName(Plan.PKG);
    n.setClassName("android.view.View");
    n.setText(s);
    n.setSelected(selected);
    n.setEnabled(true);
    n.setVisibleToUser(true);
    n.setBoundsInScreen(new Rect(120, y, 950, y + 80));
    f.read(n, 0);
  }

  Frame tabs(boolean work) {
    Frame f = frame();
    add(f, "消息", 2180, !work);
    add(f, "工作台", 2180, work);
    return f;
  }

  @Test
  public void navigationIsLimitedToTwoSteps() {
    for (String label : new String[] {"去打卡", "考勤打卡"}) {
      Rules.Route r = new Rules.Route();
      Frame inbox = tabs(false);
      add(inbox, "去打卡", 650, false);
      assertNull(inbox.entry());
      assertEquals(Rules.Action.WAIT, r.next(inbox, 3000, true));
      assertEquals(Rules.Action.OPEN_WORK, r.next(inbox, 5200, true));
      assertEquals(Rules.Action.WAIT, r.next(inbox, 7400, true));
      Frame work = tabs(true);
      add(work, label, 470, false);
      assertEquals(Rules.Action.OPEN_ATTENDANCE, r.next(work, 8400, true));
      assertEquals(Rules.Action.WAIT, r.next(work, 10500, true));
      assertEquals(Rules.Action.REVIEW, r.next(work, 18500, true));
    }
  }

  @Test
  public void noSubmissionOrUpdateButtonClicks() {
    for (String label : new String[] {"上班打卡", "下班打卡", "更新打卡", "外勤打卡", "打卡", "签到"}) {
      Frame f = tabs(true);
      add(f, label, 1250, false);
      assertNull(f.entry());
    }
    Frame page = frame();
    add(page, "考勤打卡", 70, false);
    add(page, "上班打卡", 1100, false);
    Rules.Route r = new Rules.Route();
    assertEquals(Rules.Action.WAIT, r.next(page, 6000, true));
    assertEquals(Rules.Action.MANUAL, r.next(page, 8900, true));
    assertEquals(Rules.Action.WAIT, r.next(tabs(false), 10000, true));
  }

  @Test
  public void ambiguousShortcutAndDraftDoNotNavigate() {
    Frame f = tabs(true);
    add(f, "去打卡", 440, false);
    add(f, "去打卡", 820, false);
    assertNull(f.entry());
    f.draft = true;
    assertEquals(Rules.Action.REVIEW, new Rules.Route().next(f, 6500, true));
  }

  @Test
  public void openingOnlyNeverNavigates() {
    Rules.Route r = new Rules.Route();
    assertEquals(Rules.Action.WAIT, r.next(tabs(false), 5500, false));
    assertEquals(Rules.Action.REVIEW, r.next(tabs(false), 9200, false));
  }

  @Test
  public void noChatOrOldResultsMistakenForCurrentProof() {
    Frame inbox = tabs(false);
    add(inbox, "人脸验证失败", 820, false);
    assertNull(Rules.obstacle(inbox));
    Frame f = frame();
    add(f, "下班打卡成功", 580, false);
    assertNull(Rules.obstacle(f));
    assertEquals(Rules.Action.REVIEW, new Rules.Route().next(f, 19000, true));
    add(f, "请完成人脸验证", 720, false);
    assertEquals(Rules.Result.FACE, Rules.obstacle(f));
    add(f, "不在考勤范围", 930, false);
    assertEquals(Rules.Result.LOCATION, Rules.obstacle(f));
  }

  @Test
  public void noUnrelatedAppOrEditableFields() {
    AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
    n.setBoundsInScreen(new Rect(0, 40, 890, 110));
    n.setVisibleToUser(true);
    n.setText("人脸验证");
    n.setPackageName("other.app");
    assertTrue(new Frame(n, 1080, 2340).items.isEmpty());
    n.setPackageName(Plan.PKG);
    n.setEditable(true);
    Frame f = new Frame(n, 1080, 2340);
    assertTrue(f.items.isEmpty());
    assertTrue(f.draft);
  }

  void finish(long token, int mode, Rules.Result result) {
    p.edit().putLong("run", token).apply();
    Alarm.complete(c, token, mode, result);
  }

  void receive(String action, long token) {
    new Alarm().onReceive(c, new Intent(action).putExtra("at", token));
  }

  @Test
  public void faceRaisesNotificationAndExactlyOneFollowUp() {
    finish(30, Alarm.NORMAL, Rules.Result.FACE);
    assertFalse(p.contains("run"));
    assertEquals(30L, p.getLong(Reminder.KEY, 0));
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    Notification alert = Shadows.shadowOf(nm).getNotification(Reminder.ID);
    assertEquals("需要本人验证", alert.extras.getString(Notification.EXTRA_TITLE));
    assertEquals(1, alert.actions.length);
    assertTrue(nm.getNotificationChannel(Reminder.CHANNEL).shouldVibrate());
    receive(Reminder.RECHECK, 29);
    assertTrue(p.contains(Reminder.KEY));
    receive(Reminder.RECHECK, 30);
    receive(Reminder.RECHECK, 30);
    assertFalse(p.contains(Reminder.KEY));
    assertEquals(2, p.getString("log", "").trim().split("\\n").length);
    assertTrue(p.getString("log", "").contains("再次提醒"));
    assertFalse(p.contains("run"));
  }

  @Test
  public void oldDismissCannotCancelNewReminder() {
    finish(30, Alarm.NORMAL, Rules.Result.REVIEW);
    finish(31, Alarm.NORMAL, Rules.Result.MANUAL);
    receive(Reminder.DISMISS, 30);
    assertEquals(31, p.getLong(Reminder.KEY, 0));
    receive(Reminder.DISMISS, 31);
    assertFalse(p.contains(Reminder.KEY));
    receive(Reminder.RECHECK, 31);
    assertFalse(p.getString("log", "").contains("再次提醒"));
  }

  @Test
  public void noFollowUpAfterSuccessTestOrDisabled() {
    finish(30, Alarm.TEST, Rules.Result.LOCATION);
    assertFalse(p.contains(Reminder.KEY));
    finish(31, Alarm.NORMAL, Rules.Result.SUCCESS);
    assertFalse(p.contains(Reminder.KEY));
    p.edit().putBoolean("remind", false).apply();
    finish(32, Alarm.NORMAL, Rules.Result.REVIEW);
    assertFalse(p.contains(Reminder.KEY));
  }

  @Test
  public void pauseCancelsFollowUp() {
    finish(30, Alarm.NORMAL, Rules.Result.LOCATION);
    Plan a = Store.load(c);
    a.enabled = false;
    Store.save(c, a);
    assertFalse(p.contains(Reminder.KEY));
    receive(Reminder.RECHECK, 30);
    assertFalse(p.getString("log", "").contains("再次提醒"));
  }

  @Test
  public void chatNotificationsCannotImpersonateToasts() {
    AccessibilityEvent toast =
        AccessibilityEvent.obtain(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED);
    toast.setClassName("android.widget.Toast");
    toast.getText().add("打卡成功");
    toast.setPackageName("other.app");
    assertFalse(DingService.isDingToast(toast));
    toast.setPackageName(Plan.PKG);
    assertTrue(DingService.isDingToast(toast));
    toast.setParcelableData(new Notification());
    assertFalse(DingService.isDingToast(toast));
    toast.setParcelableData(null);
    toast.setClassName("android.app.Notification");
    assertFalse(DingService.isDingToast(toast));
    toast.setClassName("android.widget.Toast");
    toast.setEventType(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    assertFalse(DingService.isDingToast(toast));
  }

  @Test
  public void onlyTheCurrentWakeTimeoutRaisesAnAlert() {
    p.edit().putLong("run", 75L).putInt("mode", Alarm.NORMAL).apply();
    receive(Alarm.TIMEOUT, 74L);
    assertFalse(p.contains(Reminder.KEY));
    assertTrue(p.contains("run"));
    receive(Alarm.TIMEOUT, 75L);
    assertEquals(75L, p.getLong(Reminder.KEY, 0));
    assertFalse(p.contains("run"));
    assertTrue(p.getString("log", "").contains("执行超时"));
  }

  @Test
  public void missingServiceAlertsInsteadOfSilentlyFailing() {
    var pm = Shadows.shadowOf(c.getPackageManager());
    ComponentName activity = new ComponentName(Plan.PKG, Plan.PKG + ".Launcher");
    pm.addActivityIfNotPresent(activity);
    IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
    filter.addCategory(Intent.CATEGORY_LAUNCHER);
    pm.addIntentFilterForActivity(activity, filter);
    assertTrue(Store.installed(c));
    Alarm.begin(c, Alarm.NORMAL);
    assertTrue(p.contains(Reminder.KEY));
    assertTrue(p.getString("log", "").contains("无障碍服务"));
    assertFalse(p.contains("run"));
  }
}
