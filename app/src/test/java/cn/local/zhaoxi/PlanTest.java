package cn.local.zhaoxi;

import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import org.junit.Test;

public class PlanTest {
  private static final ZoneId Z = ZoneId.of("Asia/Shanghai");

  private long at(String value) {
    return LocalDateTime.parse(value).atZone(Z).toInstant().toEpochMilli();
  }

  private Plan plan() {
    Plan p = new Plan();
    p.name = "测试群";
    p.enabled = true;
    p.seed = 23489;
    p.masks[0] = Plan.valid(0);
    return p;
  }

  @Test
  public void freshInstallDoesNothing() {
    Plan p = new Plan();
    assertFalse(p.enabled);
    assertEquals(0, p.mask(1));
    assertEquals("请先选择执行日期", p.validate());
    assertNull(p.next(0, Z, Set.of()));
    assertFalse(p.random[0]);
    assertFalse(p.random[1]);
  }

  @Test
  public void monthlyDefaultsAndExplicitOverride() {
    Plan p = plan();
    p.masks[0] &= ~255;
    p.masks[3] = 0;
    p.masks[4] = 1;
    assertEquals("9–31 日", Plan.days(p.masks[0]));
    assertFalse(p.selected(LocalDate.of(2026, 1, 8)));
    assertTrue(p.selected(LocalDate.of(2026, 1, 9)));
    assertEquals(at("2026-04-01T08:00"), p.next(at("2026-02-28T18:01"), Z, Set.of()).target);
    assertFalse(p.selected(LocalDate.of(2027, 3, 19)));
    assertTrue(p.selected(LocalDate.of(2027, 4, 1)));
  }

  @Test
  public void leapYearsAndShortMonths() {
    Plan p = plan();
    p.masks[0] = 0;
    p.masks[2] = Plan.bit(29);
    assertEquals(at("2028-02-29T08:00"), p.next(at("2025-02-28T07:00"), Z, Set.of()).target);
    assertEquals(at("2104-02-29T08:00"), p.next(at("2096-03-01T00:00"), Z, Set.of()).target);
    p.masks[0] = Plan.bit(31);
    assertEquals(at("2026-05-31T08:00"), p.next(at("2026-04-10T08:00"), Z, Set.of()).target);
  }

  @Test
  public void clockOrderAndYearBoundary() {
    Plan p = plan();
    p.minutes[0] = 1130;
    p.minutes[1] = 415;
    Plan.Slot first = p.next(at("2026-12-31T06:00"), Z, Set.of());
    assertEquals(1, first.index);
    assertEquals(at("2026-12-31T06:55"), first.open);
    Plan.Slot second = p.next(first.open, Z, Set.of(first.id));
    assertEquals(0, second.index);
    assertEquals(at("2027-01-01T06:55"), p.next(second.open + 1, Z, Set.of()).open);
  }

  @Test
  public void randomNeverRunsOutsideWindowAndSurvivesRestart() {
    Plan p = plan();
    p.random[0] = true;
    p.random[1] = true;
    HashSet<Long> offsets = new HashSet<>();
    for (int i = 0; i < 1500; i++) {
      LocalDate d = LocalDate.of(2026, 1, 1).plusDays(i);
      for (int slot = 0; slot < 2; slot++) {
        Plan.Slot s = p.slot(d, slot, Z);
        assertTrue(s.open >= s.start && s.open <= s.target && s.target < s.end);
        assertEquals(300000, s.end - s.start);
        assertTrue(s.validAt(s.target));
        assertFalse(s.validAt(s.end));
        assertFalse(s.validAt(s.start - 1));
        assertEquals(s.target, p.slot(d, slot, Z).target);
        offsets.add(s.target - s.start);
      }
    }
    assertTrue(offsets.size() > 260);
  }

  @Test
  public void noGroupNoPreparatoryOpen() {
    Plan p = plan();
    p.random[1] = true;
    p.group = false;
    p.name = "";
    assertNull(p.validate());
    Plan.Slot s = p.slot(LocalDate.now(), 1, Z);
    assertEquals(s.target, s.open);
    p.clock = false;
    assertNotNull(p.validate());
  }

  @Test
  public void validation() {
    Plan p = plan();
    p.minutes[1] = 480;
    assertNotNull(p.validate());
    p.random[1] = true;
    p.minutes[1] = 1439;
    assertNotNull(p.validate());
    p.minutes[1] = 1435;
    assertNull(p.validate());
    p.name = "";
    assertNotNull(p.validate());
    p.name = "a";
    p.active[0] = p.active[1] = false;
    assertNotNull(p.validate());
  }

  @Test
  public void exactGroupAndEvidence() {
    assertTrue(Rules.sameGroup("值班群（23）", "值班群"));
    assertFalse(Rules.sameGroup("值班群2", "值班群"));
    assertTrue(Rules.isClock("上班打卡成功"));
    assertFalse(Rules.isClock("发送成功"));
    assertFalse(Rules.signed("李某在北京签到 签到时间：3月8日"));
    assertTrue(Rules.signed("签到成功"));
    assertTrue(Rules.loading("正在定位中"));
    assertTrue(Rules.block("请先拍照"));
    assertTrue(Rules.block("定位失败"));
  }

  @Test
  public void noTapBeforeOrAfterOrDuringPreview() {
    assertTrue(Rules.mayTap(true, true, false, false, 5, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, false, false, 4, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, false, false, 10, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, false, false, 6, 5, 10, true, Alarm.NORMAL));
    assertFalse(Rules.mayTap(false, true, false, false, 6, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, true, false, 6, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, false, true, 6, 5, 10, false, Alarm.NORMAL));
    assertFalse(Rules.mayTap(true, true, false, false, 6, 5, 10, false, Alarm.TEST));
    assertFalse(Rules.mayTap(true, true, false, false, 6, 5, 10, false, Alarm.TEACH));
  }

  @Test
  public void staleCalibration() {
    int[] c = new int[25];
    Arrays.fill(c, 0xffee9912);
    Rules.Point m = Rules.Point.decode(new Rules.Point(1080, 2340, 540, 1450, "test", c).encode());
    assertNotNull(m);
    assertTrue(m.matches(c));
    assertTrue(m.compatible(1080, 2340, "test"));
    assertFalse(m.compatible(1080, 2320, "test"));
    assertFalse(m.compatible(1080, 2340, "other"));
    assertFalse(m.matches(new int[25]));
    assertNull(Rules.Point.decode(""));
  }
}
