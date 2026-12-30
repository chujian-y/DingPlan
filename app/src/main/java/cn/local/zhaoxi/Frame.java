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
      for (int i = 0; i < 5 && p != null; i++, p = p.getParent()) {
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
  boolean web, loading, blocked, draft;
  AccessibilityNodeInfo list;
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
      if (string(n.getClassName()).contains("WebView")) web = true;
      if (n.isScrollable() && r.height() > h / 3 && r.width() > w / 2 && list == null) list = n;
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
          blocked |= Rules.block(label);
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

  Item messages() {
    return find(
        n -> n.rect.centerY() > h * .79 && n.text.matches("消息(?:[ ,，(（]?[0-9]+[+条未读消息)）]*)?"));
  }

  boolean tabs() {
    return messages() != null && (has("工作台") || has("通讯录") || has("我的") || has("协作") || has("文档"));
  }

  boolean bottomTabs() {
    return messages() != null
        && find(
                n ->
                    n.rect.centerY() > h * .79
                        && Set.of("工作台", "通讯录", "我的", "协作", "文档").contains(n.text))
            != null;
  }

  boolean inbox(String group) {
    if (!bottomTabs()) return false;
    boolean heading = find(n -> n.rect.centerY() < h * .16 && n.text.equals("消息")) != null;
    boolean groupVisible = chat(group) != null;
    return (messages().selected() || heading || groupVisible) && (list != null || groupVisible);
  }

  boolean title(String group) {
    return find(n -> n.rect.centerY() < h * .16 && Rules.sameGroup(n.text, group)) != null;
  }

  Item entry() {
    return find(n -> n.text.equals("群签到") && n.rect.centerY() > h * .58);
  }

  Item chat(String name) {
    Item result = null;
    for (Item n : items)
      if (n.text.equals(name) && n.rect.centerY() > h * .09 && n.rect.centerY() < h * .93) {
        if (result != null && Math.abs(result.rect.centerY() - n.rect.centerY()) > h * .02)
          return null;
        result = n;
      }
    return result;
  }

  boolean signPage(String cls) {
    if (tabs() || entry() != null) return false;
    String c = cls.toLowerCase(Locale.ROOT);
    return web
        || c.contains("lightapp")
        || c.contains("webview")
        || c.contains("miniapp")
        || find(n -> n.rect.centerY() < h * .18 && (n.text.equals("群签到") || n.text.equals("签到")))
            != null;
  }

  Item button() {
    Item found = null;
    for (Item n : items)
      if (n.node.isEnabled()
          && Rules.signButton(n.text)
          && n.rect.centerY() > h * .24
          && n.rect.centerY() < h * .96
          && n.rect.centerX() > w * .17
          && n.rect.centerX() < w * .83) {
        if (found != null && Math.abs(n.rect.centerY() - found.rect.centerY()) > h * .035)
          return null;
        found = n;
      }
    return found;
  }
}
