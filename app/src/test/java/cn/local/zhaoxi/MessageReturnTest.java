package cn.local.zhaoxi;

import static cn.local.zhaoxi.BackToMessages.Step.*;
import static org.junit.Assert.*;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class MessageReturnTest {
  private static final String GROUP = "项目组";

  private AccessibilityNodeInfo label(String name, int y) {
    AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
    n.setText(name);
    n.setPackageName(Plan.PKG);
    n.setVisibleToUser(true);
    n.setEnabled(true);
    n.setBoundsInScreen(new Rect(10, y, 450, y + 70));
    return n;
  }

  private Frame screen(AccessibilityNodeInfo... labels) {
    Frame f = new Frame(labels[0], 1080, 2340);
    for (int i = 1; i < labels.length; i++) f.read(labels[i], 1);
    return f;
  }

  private Frame page() {
    return screen(label("群签到", 100), label("签到成功", 820));
  }

  private Frame chat() {
    return screen(label(GROUP + "（22）", 110), label("群签到", 2050));
  }

  private Frame tabs() {
    return screen(label("消息", 2170), label("工作台", 2170));
  }

  private Frame inbox() {
    Frame f = tabs();
    f.read(label(GROUP, 540), 1);
    return f;
  }

  private BackToMessages nav(boolean confirmed) {
    return new BackToMessages(GROUP, page().windowId, 0, confirmed);
  }

  @Test
  public void signPageToChatToInbox() {
    BackToMessages n = nav(true);
    assertEquals(WAIT, n.next(page(), "", 0));
    assertEquals(BACK, n.next(page(), "", 450));
    assertEquals(WAIT, n.next(page(), "", 900));
    assertEquals(WAIT, n.next(chat(), "", 1500));
    assertEquals(BACK, n.next(chat(), "", 1950));
    assertEquals(WAIT, n.next(chat(), "", 2600));
    assertEquals(WAIT, n.next(inbox(), "", 3100));
    assertEquals(DONE, n.next(inbox(), "", 3550));
  }

  @Test
  public void automaticDepartureDoesNotDoubleBack() {
    BackToMessages n = nav(true);
    assertEquals(WAIT, n.next(page(), "", 0));
    assertEquals(WAIT, n.next(chat(), "", 180));
    assertEquals(WAIT, n.next(inbox(), "", 400));
    assertEquals(DONE, n.next(inbox(), "", 900));
  }

  @Test
  public void otherTabSwitchesOnlyOnce() {
    BackToMessages n = nav(true);
    assertEquals(WAIT, n.next(tabs(), "", 0));
    assertEquals(MESSAGES, n.next(tabs(), "", 500));
    assertEquals(WAIT, n.next(tabs(), "", 1400));
    Frame f = tabs();
    f.messages().node.setSelected(true);
    AccessibilityNodeInfo list = label("", 450);
    list.setBoundsInScreen(new Rect(0, 300, 1080, 1950));
    list.setScrollable(true);
    f.read(list, 1);
    assertEquals(WAIT, n.next(f, "", 1900));
    assertEquals(DONE, n.next(f, "", 2400));
  }

  @Test
  public void noBlindBackInUnrelatedChatOrDraft() {
    BackToMessages n = nav(true);
    Frame other = screen(label("其他群", 130), label("群签到", 2110));
    assertEquals(WAIT, n.next(other, "", 0));
    assertEquals(WAIT, n.next(other, "", 950));
    Frame draft = chat();
    draft.read(label("保存草稿", 1350), 1);
    assertEquals(HALT, n.next(draft, "", 1450));
    assertEquals(HALT, n.next(chat(), "", BackToMessages.LIMIT_MS));
  }

  @Test
  public void receiptMissingDoesNotDismissPendingSubmit() {
    BackToMessages n = nav(false);
    assertEquals(WAIT, n.next(page(), "", 0));
    assertEquals(WAIT, n.next(page(), "", 450));
    assertEquals(WAIT, n.next(chat(), "", 900));
    assertEquals(BACK, n.next(chat(), "", 1350));
  }

  @Test
  public void neverRepeatActionDuringTransientOrStalledFrames() {
    BackToMessages n = nav(true);
    assertEquals(WAIT, n.next(chat(), "", 0));
    assertEquals(WAIT, n.next(null, "", 400));
    assertEquals(WAIT, n.next(chat(), "", 1000));
    assertEquals(BACK, n.next(chat(), "", 1450));
    assertEquals(WAIT, n.next(chat(), "", 4000));
    assertEquals(HALT, n.next(chat(), "", 9000));
  }

  private DingService run() {
    DingService s = Robolectric.setupService(DingService.class);
    s.a = new Plan();
    s.a.name = GROUP;
    s.a.clock = false;
    s.mode = Alarm.NORMAL;
    s.token = 11;
    s.sent = true;
    s.enteredRoute = true;
    s.stage = Rules.Stage.RESULT;
    s.entered = s.started = s.now();
    s.deadline = s.now() + 100;
    s.signWindow = page().windowId;
    DingService.live = s;
    Store.prefs(s).edit().clear().putLong("run", 11).putLong("until", s.deadline).commit();
    return s;
  }

  @Test
  public void successEventSurvivesNavigationAndDoesNotExtendSubmissionWindow() {
    DingService s = run();
    long limit = s.deadline;
    AccessibilityEvent e =
        AccessibilityEvent.obtain(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED);
    e.setPackageName(Plan.PKG);
    e.getText().add("签到成功");
    s.onAccessibilityEvent(e);
    assertEquals(Rules.Stage.RETURN, s.stage);
    assertEquals(limit, s.deadline);
    assertTrue(s.wrapEnd > limit);
    long t = s.now();
    s.navigate(inbox(), t);
    s.onAccessibilityEvent(e);
    s.navigate(inbox(), t + 500);
    assertFalse(s.alive());
    assertTrue(Store.prefs(s).getString("log", "").contains("收到群签到成功提示 · 已返回消息页"));
    assertEquals(0, s.wrapEnd);
  }

  @Test
  public void timeoutDoesNotEraseOriginalResult() {
    DingService s = run();
    s.returnToMessages("签到页面显示成功", true);
    s.navigate(chat(), s.now() + 10000);
    assertFalse(s.alive());
    assertTrue(Store.prefs(s).getString("log", "").contains("签到页面显示成功 · 未确认返回消息页"));
  }

  @Test
  public void testAndCalibrationNeverNavigate() {
    for (int mode : new int[] {Alarm.TEST, Alarm.TEACH}) {
      DingService s = run();
      s.mode = mode;
      s.sent = false;
      s.returnToMessages("页面显示已签到，未重复点击", true);
      assertFalse(s.alive());
      assertNull(s.navigation);
      assertFalse(Store.prefs(s).getString("log", "").contains("返回消息页"));
    }
  }
}
