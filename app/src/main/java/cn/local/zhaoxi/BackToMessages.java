package cn.local.zhaoxi;

/** One transition per recognized screen. Never press Back from a screen with home tabs. */
final class BackToMessages {
  static final long LIMIT_MS = 8500;

  enum Step {
    WAIT,
    BACK,
    MESSAGES,
    DONE,
    HALT
  }

  private enum Screen {
    SIGN,
    GROUP,
    TABS,
    INBOX,
    UNKNOWN
  }

  private final int signWindow;
  private final String group;
  private final long start;
  private final boolean confirmed;
  private boolean leftPage, leftGroup, tappedMessages;
  private Screen previous;
  private int previousId;
  private long since;

  BackToMessages(String group, int signWindow, long start, boolean confirmed) {
    this.group = group;
    this.signWindow = signWindow;
    this.start = start;
    this.confirmed = confirmed;
  }

  Step next(Frame frame, String window, long now) {
    if (now < start || now - start >= LIMIT_MS) return Step.HALT;
    if (frame == null) {
      previous = null;
      return Step.WAIT;
    }
    if (frame.w >= frame.h
        || frame.draft
        || frame.has("保存草稿")
        || frame.has("放弃编辑")
        || frame.has("确认退出")
        || frame.has("登录")
        || frame.has("发送")) return Step.HALT;
    Screen screen = classify(frame, window);
    if (screen != previous || previousId != frame.windowId) {
      previous = screen;
      previousId = frame.windowId;
      since = now;
      return Step.WAIT;
    }
    // Let DingTalk finish its own automatic page transitions before taking another action.
    if (now - since < 400) return Step.WAIT;
    switch (screen) {
      case INBOX:
        return Step.DONE;
      case TABS:
        if (tappedMessages) return Step.WAIT;
        tappedMessages = true;
        return Step.MESSAGES;
      case GROUP:
        if (leftGroup || tappedMessages) return Step.WAIT;
        leftGroup = true;
        return Step.BACK;
      case SIGN:
        if (leftPage || leftGroup || tappedMessages) return Step.WAIT;
        leftPage = true;
        return Step.BACK;
      default:
        return Step.WAIT;
    }
  }

  private Screen classify(Frame f, String window) {
    if (f.inbox(group)) return Screen.INBOX;
    if (f.bottomTabs()) return Screen.TABS;
    if (f.messages() != null || f.tabs()) return Screen.UNKNOWN;
    if (f.title(group) && f.entry() != null) return Screen.GROUP;
    // Without success evidence, leave a potentially pending submission untouched.
    if (confirmed && f.windowId == signWindow && f.signPage(window) && !f.loading && !f.blocked)
      return Screen.SIGN;
    return Screen.UNKNOWN;
  }
}
