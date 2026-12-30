package cn.local.zhaoxi;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;
import java.util.function.Predicate;

final class Frame {
  static final class Item {
    final AccessibilityNodeInfo node;
    final Rect rect;
    final String text;

    Item(AccessibilityNodeInfo n, Rect r, String s) {
      node = n;
      rect = r;
      text = s;
    }

    boolean selected() {
      AccessibilityNodeInfo p = node;
      for (int i = 0; i < 3 && p != null; i++, p = p.getParent())
        if (p.isSelected() || p.isChecked()) return true;
      return false;
    }

    boolean click() {
      AccessibilityNodeInfo p = node;
      for (int i = 0; i < 4 && p != null; i++, p = p.getParent()) {
        if (!Plan.PKG.equals(string(p.getPackageName())) || p.isEditable() || p.isPassword())
          return false;
        if (p.isEnabled()
            && p.isClickable()
            && p.isVisibleToUser()
            && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
      }
      return false;
    }
  }

  final ArrayList<Item> items = new ArrayList<>();
  final int w, h, windowId;
  boolean loading, draft;
  int visited;

  Frame(AccessibilityNodeInfo root, int width, int height) {
    windowId = root.getWindowId();
    w = width;
    h = height;
    read(root, 0);
  }

  static String string(CharSequence s) {
    return s == null ? "" : s.toString().trim();
  }

  void read(AccessibilityNodeInfo n, int depth) {
    if (n == null
        || depth > 48
        || ++visited > 1000
        || !Plan.PKG.contentEquals(string(n.getPackageName()))) return;
    Rect r = new Rect();
    n.getBoundsInScreen(r);
    if (n.isVisibleToUser() && r.intersect(0, 0, w, h)) {
      // Never keep editor contents. A non-empty editor is a reason to leave the UI alone.
      if (n.isEditable()
          && !n.isShowingHintText()
          && n.getText() != null
          && n.getText().length() > 0) draft = true;
      if (!n.isEditable() && !n.isPassword()) {
        String label = string(n.getText());
        if (label.isEmpty()) label = string(n.getContentDescription());
        if (!label.isEmpty() && label.length() < 160) {
          items.add(new Item(n, r, label));
          loading |= Rules.loading(label);
        }
      }
    }
    for (int i = 0; i < n.getChildCount() && visited < 1000; i++) read(n.getChild(i), depth + 1);
  }

  Item find(Predicate<Item> rule) {
    for (Item item : items) if (rule.test(item)) return item;
    return null;
  }

  boolean has(String text) {
    return find(n -> n.text.equals(text)) != null;
  }

  Item workTab() {
    Item work = find(n -> n.rect.centerY() > h * .79 && n.text.equals("工作台"));
    if (work == null) return null;
    return find(
                n ->
                    n.rect.centerY() > h * .79
                        && (n.text.startsWith("消息")
                            || Set.of("通讯录", "我的", "协作", "文档").contains(n.text)))
            == null
        ? null
        : work;
  }

  boolean atWork() {
    Item work = workTab();
    return work != null
        && (work.selected()
            || find(n -> n.rect.centerY() < h * .18 && n.text.equals("工作台")) != null);
  }

  Item entry() {
    if (!atWork()) return null;
    Item result = null;
    for (Item n : items) {
      if (n.rect.centerY() < h * .09
          || n.rect.centerY() > h * .79
          || !(n.text.equals("去打卡") || n.text.equals("考勤打卡"))) continue;
      if (result != null && !result.rect.equals(n.rect)) return null;
      result = n;
    }
    return result;
  }

  boolean attendancePage() {
    return workTab() == null
        && (find(n -> n.rect.centerY() < h * .2 && n.text.equals("考勤打卡")) != null
            || has("上班打卡")
            || has("下班打卡")
            || has("更新打卡"));
  }
}
