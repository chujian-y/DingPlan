package cn.local.zhaoxi;

import android.accessibilityservice.*;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;

public final class DingService extends AccessibilityService {
  static DingService live;
  final Handler h = new Handler(Looper.getMainLooper());
  long token, deadline, started, seenAt, lostSince, successAt;
  int mode;
  Plan a;
  Rules.Route route;
  Rules.Result toastIssue;
  OwnerUnlock unlock;
  boolean relock;
  final Runnable poll =
      () -> {
        try {
          step();
        } catch (RuntimeException ex) {
          stop("页面变化，已停止");
        }
      };
  final Runnable watch = () -> stop("超时，请检查后台弹出、锁屏显示权限");

  @Override
  public void onServiceConnected() {
    live = this;
    if (Store.prefs(this).getLong("run", 0) != 0) Alarm.cancel(this, "服务已重启，未重复操作");
    if (Store.prefs(this).getLong("next", 0) == 0) Alarm.schedule(this);
  }

  @Override
  public void onDestroy() {
    if (live == this) {
      if (token != 0) stop("无障碍服务关闭");
      clear();
      live = null;
    }
    super.onDestroy();
  }

  @Override
  public void onInterrupt() {
    if (token != 0) stop("系统中断了任务");
  }

  boolean alive() {
    return token != 0 && Store.prefs(this).getLong("run", 0) == token;
  }

  long now() {
    return System.currentTimeMillis();
  }

  void wake(long id) {
    clear();
    token = id;
    SharedPreferences p = Store.prefs(this);
    mode = p.getInt("mode", 0);
    deadline = p.getLong("until", 0);
    a = Store.load(this);
    route = new Rules.Route();
    h.postDelayed(watch, Math.min(22000, Math.max(1, deadline - now())));
    startActivity(
        new Intent(this, WakeActivity.class)
            .putExtra("run", id)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
  }

  void startFlow(long id) {
    if (!alive() || token != id) return;
    h.removeCallbacks(watch);
    started = now();
    h.postDelayed(watch, Math.max(1, deadline - started));
    again(550);
  }

  void clear() {
    h.removeCallbacksAndMessages(null);
    if (unlock != null) unlock.erase();
    unlock = null;
    if (relock && !performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN))
      Store.record(this, "系统未确认重新锁屏，请手动检查");
    relock = false;
    token = 0;
    started = 0;
    seenAt = lostSince = successAt = 0;
    route = null;
    toastIssue = null;
  }

  void again(long delay) {
    h.removeCallbacks(poll);
    h.postDelayed(poll, delay);
  }

  void stop(String text) {
    if (alive()) Alarm.fail(this, token, "任务中止", text);
  }

  void result(Rules.Result r) {
    if (!alive()) return;
    Alarm.complete(this, token, mode, r);
  }

  private boolean sameDingWindow(Frame f) {
    AccessibilityNodeInfo root = getRootInActiveWindow();
    return root != null
        && root.getWindowId() == f.windowId
        && Plan.PKG.equals(Frame.string(root.getPackageName()));
  }

  static boolean isDingToast(AccessibilityEvent e) {
    return e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
        && Plan.PKG.equals(Frame.string(e.getPackageName()))
        && !(e.getParcelableData() instanceof Notification)
        && "android.widget.Toast".equals(Frame.string(e.getClassName()));
  }

  @Override
  public void onAccessibilityEvent(AccessibilityEvent e) {
    if (started == 0 || !alive() || !isDingToast(e)) return;
    for (CharSequence value : e.getText()) {
      String msg = Frame.string(value);
      Rules.Result issue = Rules.obstacle(msg);
      if (issue != null) toastIssue = issue;
      // Never infer a new punch from chat messages or old records on a page.
      if (successAt == 0 && Rules.isClock(msg)) successAt = now();
    }
  }

  Frame frame() {
    AccessibilityNodeInfo root = getRootInActiveWindow();
    if (root == null || !Plan.PKG.equals(Frame.string(root.getPackageName()))) return null;
    Rect bounds = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
    return new Frame(root, bounds.width(), bounds.height());
  }

  void step() {
    if (!alive()) {
      clear();
      return;
    }
    long t = now();
    if (t >= deadline || t < started) {
      result(Rules.Result.REVIEW);
      return;
    }
    if (getSystemService(KeyguardManager.class).isKeyguardLocked()) {
      stop("手机仍处于锁屏状态");
      return;
    }
    if (toastIssue != null) {
      result(toastIssue);
      return;
    }
    Frame f = frame();
    if (f == null) {
      if (lostSince == 0) lostSince = t;
      if (t - lostSince < (seenAt == 0 ? 12000 : 1600)) again(400);
      else result(Rules.Result.REVIEW);
      return;
    }
    lostSince = 0;
    if (seenAt == 0) seenAt = t;
    Rules.Result issue = Rules.obstacle(f);
    if (issue != null) {
      result(issue);
      return;
    }
    if (successAt != 0) {
      if (t - successAt >= 2500 && !f.loading) result(Rules.Result.SUCCESS);
      else again(400);
      return;
    }
    Rules.Action action = route.next(f, t - seenAt, a.enter);
    switch (action) {
      case REVIEW:
        result(Rules.Result.REVIEW);
        return;
      case MANUAL:
        result(Rules.Result.MANUAL);
        return;
      case OPEN_WORK:
      case OPEN_ATTENDANCE:
        Frame.Item item = action == Rules.Action.OPEN_WORK ? f.workTab() : f.entry();
        if (item == null || !sameDingWindow(f) || !item.click()) {
          result(Rules.Result.REVIEW);
          return;
        }
        break;
      default:
        break;
    }
    again(450);
  }
}
