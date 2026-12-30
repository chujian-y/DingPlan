package cn.local.zhaoxi;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Plan {
  static final String PKG = "com.alibaba.android.rimet";
  static final int WINDOW = 300, PREPARE = 23;
  final int[] minutes = {480, 1080};
  final boolean[] random = {false, false}, active = {true, true};
  // Zero represents the recurring selection. -1 inherits it; a month mask of 0 is deliberately
  // empty.
  final int[] masks = new int[13];
  boolean enabled, clock = true, group = true;
  String name = "";
  long seed;

  Plan() {
    Arrays.fill(masks, -1);
    masks[0] = 0;
  }

  static int bit(int day) {
    return 1 << (day - 1);
  }

  static int valid(int month) {
    return -1 >>> (32 - (month == 0 ? 31 : Month.of(month).maxLength()));
  }

  int mask(int month) {
    return (masks[month] == -1 ? masks[0] : masks[month]) & valid(month);
  }

  boolean selected(LocalDate d) {
    return (mask(d.getMonthValue()) & bit(d.getDayOfMonth())) != 0;
  }

  static String time(int minute) {
    return LocalTime.of(minute / 60, minute % 60)
        .format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
  }

  String range(int i) {
    return time(minutes[i]) + (random[i] ? " – " + time((minutes[i] + 5) % 1440) : "");
  }

  static String days(int mask) {
    List<String> out = new ArrayList<>();
    for (int i = 1; i <= 31; i++)
      if ((mask & bit(i)) != 0) {
        int first = i;
        while (i < 31 && (mask & bit(i + 1)) != 0) i++;
        out.add(first == i ? i + "" : first + "–" + i);
      }
    return out.isEmpty() ? "未选择" : String.join("、", out) + " 日";
  }

  String validate() {
    boolean any = false;
    for (int m = 1; m <= 12; m++) any |= mask(m) != 0;
    if (!any) return "请先选择执行日期";
    if (!active[0] && !active[1]) return "请至少启用一个时段";
    for (int i = 0; i < 2; i++)
      if (active[i] && random[i] && minutes[i] > 1435) return "随机时段不能跨到次日，请将开始时间调至 23:55 或更早";
    int gap = Math.abs(minutes[1] - minutes[0]);
    if (active[0] && active[1] && Math.min(gap, 1440 - gap) < (random[0] || random[1] ? 6 : 2))
      return "时段过近，请为两次执行留出间隔（随机 6 分钟，定时 2 分钟）";
    if (!clock && !group) return "请至少选择一种任务";
    if (group && name.isEmpty()) return "请填写完整群名，或关闭群签到";
    return null;
  }

  static class Slot {
    final int index;
    final long start, open, target, end;
    final String id;

    Slot(int i, String key, long t, int offset, boolean random, boolean group) {
      index = i;
      id = key;
      start = t;
      target = t + offset * 1000L;
      open = group ? Math.max(t, target - PREPARE * 1000L) : target;
      end = t + (random ? WINDOW : 105) * 1000L;
    }

    boolean validAt(long now) {
      return now >= open && now < end;
    }
  }

  Slot slot(LocalDate d, int i, ZoneId zone) {
    long start = d.atStartOfDay().plusMinutes(minutes[i]).atZone(zone).toInstant().toEpochMilli();
    long mix =
        seed ^ (d.toEpochDay() * 0x9E3779B97F4A7C15L) ^ (long) minutes[i] * 100003L ^ (i * 7919L);
    int offset = random[i] ? new Random(mix).nextInt(WINDOW) : 0;
    return new Slot(i, d + "/" + i + "/" + minutes[i], start, offset, random[i], group);
  }

  Slot next(long now, ZoneId zone, Set<String> consumed) {
    if (!enabled || validate() != null) return null;
    LocalDate from = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
    // A user can select February 29 alone, including across a skipped century.
    for (int n = 0; n <= 366 * 8; n++) {
      LocalDate d = from.plusDays(n);
      if (!selected(d)) continue;
      Slot best = null;
      for (int i = 0; i < 2; i++)
        if (active[i]) {
          Slot s = slot(d, i, zone);
          if (s.target < now || consumed.contains(s.id)) continue;
          if (best == null || s.open < best.open) best = s;
        }
      if (best != null) return best;
    }
    return null;
  }
}
