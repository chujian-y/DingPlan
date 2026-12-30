package cn.local.zhaoxi;

import android.app.KeyguardManager;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

/**
 * Only a previously verified owner can opt in. Never send taps by coordinate, retry, or inspect
 * entered text.
 */
final class OwnerUnlock {
  private final DingService service;
  private final long token;
  private final KeyguardManager guard;
  private char[] code;
  private int index;

  OwnerUnlock(DingService s) {
    service = s;
    token = s.token;
    guard = s.getSystemService(KeyguardManager.class);
  }

  private static final String SYSTEM = "com.android.systemui";

  private AccessibilityNodeInfo systemRoot() {
    if (!service.alive()
        || service.token != token
        || service.mode != Alarm.NORMAL
        || service.started != 0
        || !guard.isDeviceLocked()
        || !guard.isKeyguardLocked()
        || service.now() >= service.deadline) return null;
    AccessibilityNodeInfo n = service.getRootInActiveWindow();
    return n != null && SYSTEM.contentEquals(Frame.string(n.getPackageName())) ? n : null;
  }

  private AccessibilityNodeInfo control(AccessibilityNodeInfo root, String id) {
    if (root == null) return null;
    List<AccessibilityNodeInfo> nodes =
        root.findAccessibilityNodeInfosByViewId(SYSTEM + ":id/" + id);
    if (nodes.size() != 1) return null;
    AccessibilityNodeInfo n = nodes.get(0);
    return n.isVisibleToUser() && n.isEnabled() && SYSTEM.equals(Frame.string(n.getPackageName()))
        ? n
        : null;
  }

  void start() {
    if (service.token != token || service.started != 0 || !guard.isDeviceLocked()) return;
    code = Vault.take(service);
    if (code == null) {
      fail();
      return;
    }
    try {
      AccessibilityNodeInfo root = systemRoot();
      AccessibilityNodeInfo field = control(root, "passwordEntry");
      if (field != null
          && field.isEditable()
          && field.isPassword()
          && field.isFocused()
          && field
              .getActionList()
              .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER)) {
        Bundle b = new Bundle();
        b.putCharSequence(
            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, new String(code));
        erase();
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
            || systemRoot() == null
            || !field.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) fail();
        return;
      }
      if (control(root, "pinEntry") == null) {
        fail();
        return;
      }
      for (char c : code)
        if (c < '0' || c > '9') {
          fail();
          return;
        }
      for (int i = 0; i < 10; i++)
        if (control(root, "key" + i) == null) {
          fail();
          return;
        }
      digit();
    } catch (RuntimeException e) {
      fail();
    }
  }

  void digit() {
    if (code == null) return;
    try {
      AccessibilityNodeInfo root = systemRoot();
      if (root == null || control(root, "pinEntry") == null) {
        erase();
        return;
      }
      boolean last = index == code.length;
      AccessibilityNodeInfo key = control(root, last ? "key_enter" : "key" + code[index]);
      if (last && key == null) {
        erase();
        return;
      }
      if (key == null
          || !key.isClickable()
          || !key.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        fail();
        return;
      }
      if (last) {
        erase();
        return;
      }
      index++;
      service.h.postDelayed(this::digit, index == code.length ? 550 : 160);
    } catch (RuntimeException e) {
      fail();
    }
  }

  void erase() {
    if (code != null) Arrays.fill(code, '\0');
    code = null;
  }

  void fail() {
    erase();
    if (service.token == token) service.stop("锁屏界面无法确认，自动输入已暂停");
  }
}
