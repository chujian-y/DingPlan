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
  long token, deadline, target, started, entered, stable, seenAt;
  Plan a;
  int mode, backs, scrolls;
  boolean clockSeen, sent, enteredRoute, tabClicked;
  String window = "";
  Rules.Stage stage;
  BackToMessages navigation;
  String outcome;
  int signWindow;
  long wrapEnd;
  long lostSince;
  Rules.Point mark;
  View overlay;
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
    target = p.getLong("target", 0);
    a = Store.load(this);
    mark = Rules.Point.decode(p.getString("point", ""));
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
    entered = started;
    stage = Rules.Stage.LIST;
    h.postDelayed(watch, Math.max(1, deadline - started));
    again(550);
  }

  void clear() {
    h.removeCallbacksAndMessages(null);
    dropOverlay();
    if (unlock != null) unlock.erase();
    unlock = null;
    if (relock && !performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN))
      Store.record(this, "系统未确认重新锁屏，请手动检查");
    relock = false;
    token = 0;
    started = 0;
    entered = 0;
    stable = 0;
    seenAt = 0;
    stage = null;
    navigation = null;
    outcome = null;
    wrapEnd = 0;
    lostSince = 0;
    signWindow = -1;
    window = "";
    clockSeen = false;
    sent = false;
    enteredRoute = false;
    tabClicked = false;
    backs = 0;
    scrolls = 0;
  }

  void dropOverlay() {
    if (overlay != null) {
      try {
        getSystemService(WindowManager.class).removeViewImmediate(overlay);
      } catch (IllegalArgumentException ignored) {
      }
      overlay = null;
    }
  }

  void again(long delay) {
    h.removeCallbacks(poll);
    h.postDelayed(poll, delay);
  }

  void end(String text) {
    if (!alive()) return;
    String prefix = mode == Alarm.TEACH ? "按钮校准" : mode == Alarm.TEST ? "路线试跑" : "定时任务";
    String clock = a.clock && seenAt != 0 ? (clockSeen ? "收到打卡成功提示" : "已打开钉钉，极速结果待核对") : "";
    Alarm.finish(
        this, token, prefix, clock + (clock.isEmpty() || text.isEmpty() ? "" : " · ") + text);
  }

  void stop(String text) {
    if (stage == Rules.Stage.RETURN) {
      end(outcome + " · 未确认返回消息页");
      return;
    }
    end(sent ? "已点群签到，结果待核对" : text);
  }

  void watchUntil(long time) {
    wrapEnd = time;
    h.removeCallbacks(watch);
    h.postDelayed(watch, Math.max(1, time - now()));
    Alarm.reserveCleanup(this, token, time);
  }

  void returnToMessages(String result, boolean confirmed) {
    if (!alive()) return;
    if (mode != Alarm.NORMAL || !enteredRoute || !a.group) {
      end(result);
      return;
    }
    if (stage == Rules.Stage.RETURN) return;
    outcome = result;
    stage = Rules.Stage.RETURN;
    long start = now();
    navigation = new BackToMessages(a.name, signWindow, start, confirmed);
    watchUntil(start + BackToMessages.LIMIT_MS);
    again(550);
  }

  void navigate(Frame f, long t) {
    switch (navigation.next(f, window, t)) {
      case DONE:
        end(outcome + " · 已返回消息页");
        return;
      case HALT:
        stop("返回中止");
        return;
      case WAIT:
        again(450);
        return;
      case BACK:
        if (!sameDingWindow(f) || !performGlobalAction(GLOBAL_ACTION_BACK)) {
          stop("返回中止");
          return;
        }
        break;
      case MESSAGES:
        if (!sameDingWindow(f) || !click(f.messages())) {
          stop("无法切换消息页");
          return;
        }
        break;
    }
    again(850);
  }

  private boolean sameDingWindow(Frame f) {
    AccessibilityNodeInfo root = getRootInActiveWindow();
    return root != null
        && root.getWindowId() == f.windowId
        && Plan.PKG.equals(Frame.string(root.getPackageName()));
  }

  @Override
  public void onAccessibilityEvent(AccessibilityEvent e) {
    if (token == 0 || started == 0 || !Plan.PKG.equals(Frame.string(e.getPackageName()))) return;
    if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
      String cls = Frame.string(e.getClassName());
      if (!cls.startsWith("android.") && !cls.startsWith("androidx.")) window = cls;
    }
    if (e.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
    for (CharSequence value : e.getText()) {
      String msg = Frame.string(value);
      if (Rules.isClock(msg)) clockSeen = true;
      if (stage == Rules.Stage.RESULT && sent && Rules.signed(msg)) {
        returnToMessages("收到群签到成功提示", true);
        return;
      }
      if (stage == Rules.Stage.RESULT && sent && msg.contains("签到失败")) {
        end("群签到失败，请手动检查");
        return;
      }
    }
  }

  Frame frame() {
    AccessibilityNodeInfo root = getRootInActiveWindow();
    if (root == null || !Plan.PKG.equals(Frame.string(root.getPackageName()))) return null;
    Rect bounds = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
    return new Frame(root, bounds.width(), bounds.height());
  }

  boolean tap(int x, int y) {
    Path p = new Path();
    p.moveTo(x, y);
    return dispatchGesture(
        new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, 80))
            .build(),
        null,
        null);
  }

  boolean click(Frame.Item item) {
    return item.click() || tap(item.rect.centerX(), item.rect.centerY());
  }

  void step() {
    if (!alive()) {
      clear();
      return;
    }
    long t = now();
    if (t >= (wrapEnd != 0 ? wrapEnd : deadline) || t < started) {
      stop("已超出时段，未继续操作");
      return;
    }
    // A page closing can leave the active window briefly empty.
    if (getSystemService(KeyguardManager.class).isKeyguardLocked()) {
      stop("手机仍处于锁屏状态");
      return;
    }
    Frame f = frame();
    if (f == null) {
      if (lostSince == 0) lostSince = t;
      if ((stage == Rules.Stage.RETURN || stage == Rules.Stage.RESULT) && t - lostSince < 1400) {
        if (stage == Rules.Stage.RETURN) navigation.next(null, window, t);
        again(250);
        return;
      }
      if (seenAt == 0 && t - started < 14000) again(500);
      else stop("钉钉未在前台，已停止");
      return;
    }
    lostSince = 0;
    if (stage == Rules.Stage.RETURN) {
      navigate(f, t);
      return;
    }
    if (seenAt == 0) seenAt = t;
    if (stage == Rules.Stage.RESULT) {
      if (f.signPage(window) && f.find(n -> Rules.signed(n.text)) != null)
        returnToMessages("签到页面显示成功", true);
      else if (t - entered >= 10000) {
        if (f.bottomTabs() || (f.title(a.name) && f.entry() != null))
          returnToMessages("已点群签到，结果待核对", false);
        else end("已点群签到，结果待核对 · 未确认返回消息页");
      } else again(600);
      return;
    }
    if (f.w >= f.h) {
      stop("请使用手机竖屏");
      return;
    }
    if (t - seenAt < (a.clock && !clockSeen ? 7500 : 1800)) {
      again(450);
      return;
    }
    if (!a.group && mode != Alarm.TEACH) {
      end("");
      return;
    }
    if (stage == Rules.Stage.LIST || stage == Rules.Stage.CHAT) {
      if (f.title(a.name) && f.entry() != null && !f.tabs()) {
        if (!click(f.entry())) {
          stop("群签到入口不可点击");
          return;
        }
        stage = Rules.Stage.PAGE;
        entered = t;
        enteredRoute = true;
        stable = 0;
        again(850);
        return;
      }
      if (stage == Rules.Stage.CHAT) {
        if (t - entered > 9500) stop("未同时找到群标题与底部「群签到」，请核对完整群名和入口");
        else again(550);
        return;
      }
      if (f.tabs()) {
        if (!tabClicked) {
          click(f.messages());
          tabClicked = true;
          entered = t;
          again(1200);
          return;
        }
        Frame.Item chat = f.chat(a.name);
        if (chat != null) {
          if (!click(chat)) {
            stop("无法打开群聊");
            return;
          }
          stage = Rules.Stage.CHAT;
          entered = t;
          again(850);
          return;
        }
        if (t - entered < 2200) {
          again(500);
          return;
        }
        if (f.list != null
            && scrolls++ < 3
            && f.list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
          entered = t;
          again(900);
          return;
        }
        stop("未找到唯一匹配的群，请置顶并核对全名");
        return;
      }
      if (t - entered < 3800) {
        again(600);
        return;
      }
      if (backs++ < 3 && !f.has("登录") && !f.has("发送") && !f.has("保存草稿")) {
        performGlobalAction(GLOBAL_ACTION_BACK);
        entered = t;
        again(1200);
        return;
      }
      stop("无法返回消息列表，请先登录钉钉并打开消息页");
      return;
    }
    if (t - entered > 39000 && mode != Alarm.TEACH) {
      stop("未找到签到按钮，请使用按钮校准");
      return;
    }
    if (!enteredRoute || !f.signPage(window) || f.loading) {
      stable = 0;
      again(550);
      return;
    }
    if (f.blocked) {
      stop("定位或页面要求人工处理，未提交");
      return;
    }
    if (f.find(n -> Rules.signed(n.text) || n.text.equals("已签到")) != null) {
      signWindow = f.windowId;
      returnToMessages("页面显示已签到，未重复点击", true);
      return;
    }
    if (stable == 0) stable = t;
    if (t - stable < 4600) {
      again(420);
      return;
    }
    if (mode == Alarm.TEACH) {
      Calibration.teach(this, f);
      return;
    }
    if (t < target) {
      again(Math.min(450, target - t));
      return;
    }
    Frame.Item button = f.button();
    if (mark != null) {
      if (!mark.compatible(f.w, f.h, scope(f))) {
        stop("校准页面或尺寸已变化，请重新校准");
        return;
      }
      Calibration.sample(this, mark.x, mark.y, f, false);
      return;
    }
    if (button == null) {
      again(650);
      return;
    }
    if (mode == Alarm.TEST) {
      end("找到签到按钮，试跑未提交");
      return;
    }
    submit(f, button);
  }

  String scope(Frame f) {
    return window + "-" + (f.web ? "web" : "view");
  }

  void submit(Frame f, Frame.Item button) {
    if (!alive()
        || !Rules.mayTap(
            enteredRoute,
            f.signPage(window),
            f.blocked,
            f.loading,
            now(),
            target,
            deadline,
            sent,
            mode)) {
      stop("不符合提交条件，未点击");
      return;
    }
    signWindow = f.windowId;
    sent = true;
    stage = Rules.Stage.RESULT;
    entered = now();
    // A rejected node action may already have affected the app. Never send a second submit gesture.
    boolean ok =
        button != null && button.node.isClickable()
            ? button.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            : button != null
                ? tap(button.rect.centerX(), button.rect.centerY())
                : tap(mark.x, mark.y);
    if (!ok) {
      end("未能派发点击，请手动核对");
      return;
    }
    watchUntil(entered + 12000);
    again(650);
  }
}
