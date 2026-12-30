package cn.local.zhaoxi;

import java.util.*;
import java.util.regex.Pattern;

final class Rules {
  enum Stage {
    LIST,
    CHAT,
    PAGE,
    RESULT,
    RETURN
  }

  private static final Pattern MEMBERS = Pattern.compile("\\s*[（(]\\d+[）)]$");

  static boolean sameGroup(String title, String name) {
    if (name.isEmpty()) return false;
    return title.equals(name) || MEMBERS.matcher(title).replaceFirst("").equals(name);
  }

  static boolean isClock(String text) {
    return text.matches("(?s).*(?:上班|下班|极速|考勤)打卡(?:已)?成功.*")
        || text.matches("^(?:打卡成功|已成功打卡)(?:[！!，,。\\s].*)?$");
  }

  static boolean signed(String text) {
    return text.matches("^(?:群签到成功|签到成功|已成功签到)(?:[！!，,。\\s].*)?$");
  }

  static boolean signButton(String text) {
    return Set.of("签到", "立即签到", "点击签到", "我要签到", "确认签到").contains(text);
  }

  static boolean loading(String s) {
    return s.contains("定位中")
        || s.contains("获取定位中")
        || s.contains("正在定位")
        || s.contains("获取位置中")
        || s.contains("正在获取位置")
        || s.contains("正在加载")
        || s.contains("加载中");
  }

  static boolean block(String s) {
    return s.contains("定位失败")
        || s.contains("获取位置失败")
        || s.contains("定位服务未开启")
        || s.contains("请开启定位")
        || s.contains("不在签到范围")
        || s.contains("超出签到范围")
        || s.contains("无法定位")
        || s.contains("位置获取失败")
        || s.contains("请拍照")
        || s.contains("请先拍照")
        || s.contains("人脸识别")
        || s.contains("请完成验证")
        || s.contains("需要拍照")
        || s.contains("未获取到位置")
        || s.contains("权限不足")
        || s.contains("请先登录")
        || s.contains("请填写必填")
        || s.contains("重新登录");
  }

  static boolean mayTap(
      boolean route,
      boolean visible,
      boolean blocked,
      boolean loading,
      long now,
      long target,
      long until,
      boolean sent,
      int mode) {
    return route
        && visible
        && !blocked
        && !loading
        && now >= target
        && now < until
        && !sent
        && mode == Alarm.NORMAL;
  }

  static final class Point {
    final int w, h, x, y;
    final String page;
    final int[] rgb;

    Point(int w, int h, int x, int y, String page, int[] rgb) {
      this.w = w;
      this.h = h;
      this.x = x;
      this.y = y;
      this.page = page;
      this.rgb = rgb;
    }

    boolean compatible(int width, int height, String scope) {
      return w == width && h == height && page.equals(scope);
    }

    boolean matches(int[] sample) {
      int good = 0;
      if (sample.length != rgb.length || sample.length != 25) return false;
      for (int i = 0; i < sample.length; i++) {
        int a = rgb[i], b = sample[i], max = 0;
        for (int shift = 0; shift <= 16; shift += 8)
          max = Math.max(max, Math.abs(((a >> shift) & 255) - ((b >> shift) & 255)));
        if (max <= 36) good++;
      }
      return good >= 20;
    }

    String encode() {
      StringBuilder s = new StringBuilder(w + ";" + h + ";" + x + ";" + y + ";" + page);
      for (int c : rgb) s.append(';').append(c);
      return s.toString();
    }

    static Point decode(String value) {
      String[] t = value.split(";");
      if (t.length != 30) return null;
      try {
        int[] v = new int[25];
        for (int i = 0; i < 25; i++) v[i] = Integer.parseInt(t[i + 5]);
        return new Point(
            Integer.parseInt(t[0]),
            Integer.parseInt(t[1]),
            Integer.parseInt(t[2]),
            Integer.parseInt(t[3]),
            t[4],
            v);
      } catch (NumberFormatException e) {
        return null;
      }
    }
  }
}
