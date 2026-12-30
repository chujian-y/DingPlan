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
  public void noPreparatoryOpen() {
    Plan p = plan();
    p.random[1] = true;
    assertNull(p.validate());
    Plan.Slot s = p.slot(LocalDate.now(), 1, Z);
    assertEquals(s.target, s.open);
    p.enter = false;
    assertNull(p.validate());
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
    p.active[0] = p.active[1] = false;
    assertNotNull(p.validate());
  }

  @Test
  public void onlyExplicitClockSuccessCounts() {
    assertTrue(Rules.isClock("上班打卡成功"));
    assertTrue(Rules.isClock("下班打卡成功，辛苦了"));
    assertFalse(Rules.isClock("昨日上班打卡成功"));
    assertFalse(Rules.isClock("上班打卡成功率"));
    assertFalse(Rules.isClock("已打卡"));
    assertFalse(Rules.isClock("打卡成功，请先完成人脸识别"));
  }

  @Test
  public void verificationRequiresHandoff() {
    for (String label : new String[] {"人脸识别", "请进行活体检测", "请正对镜头", "请先拍照", "请刷脸"}) {
      assertEquals(label, Rules.Result.FACE, Rules.obstacle(label));
    }
    assertEquals(Rules.Result.BLOCKED, Rules.obstacle("人脸验证失败"));
    assertEquals(Rules.Result.BLOCKED, Rules.obstacle("打卡失败"));
    assertNull(Rules.obstacle("已进入考勤范围"));
    assertTrue(Rules.loading("正在定位中"));
  }

  @Test
  public void outsideOrNoFixIsNeverSuccess() {
    for (String label :
        new String[] {"不在考勤范围内", "当前不在打卡范围", "定位失败", "无法定位", "未进入考勤范围", "超出打卡范围", "未开启定位服务"}) {
      assertEquals(label, Rules.Result.LOCATION, Rules.obstacle(label));
    }
  }
}
