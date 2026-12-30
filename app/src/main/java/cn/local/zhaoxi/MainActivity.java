package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;

public final class MainActivity extends Activity {
  static final int INK = 0xff182743,
      MUTE = 0xff586982,
      BLUE = 0xff2354d6,
      PALE = 0xffeaf0ff,
      WHITE = Color.WHITE,
      RED = 0xffb34231,
      OK = 0xff087960;
  ScrollView scroll;
  LinearLayout screen, top, root;
  boolean inSettings;
  Plan a;
  Updates updates;
  boolean foreground;
  final Handler h = new Handler(Looper.getMainLooper());
  final SharedPreferences.OnSharedPreferenceChangeListener observer =
      (prefs, key) -> {
        if (foreground && ("log".equals(key) || "run".equals(key) || "next".equals(key))) refresh();
      };

  int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  LinearLayout.LayoutParams box(int w, int ht) {
    return new LinearLayout.LayoutParams(w, ht);
  }

  LinearLayout.LayoutParams flex() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  LinearLayout stack(boolean row) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
    if (row) l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  static void bold(TextView t) {
    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
  }

  TextView text(String s, int size, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setLineSpacing(2, 1.03f);
    t.setPadding(0, dp(3), 0, dp(3));
    return t;
  }

  GradientDrawable bg(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  void click(View v, Runnable fn) {
    v.setOnClickListener(x -> fn.run());
  }

  TextView button(String name, boolean primary, Runnable action) {
    TextView t = text(name, 15, primary ? WHITE : BLUE);
    bold(t);
    t.setGravity(Gravity.CENTER);
    t.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x221d42a0), bg(primary ? BLUE : PALE, 14), null));
    t.setMinHeight(dp(48));
    t.setPadding(dp(8), dp(6), dp(8), dp(6));
    click(t, action);
    return t;
  }

  LinearLayout card() {
    LinearLayout b = stack(false);
    b.setPadding(dp(17), dp(14), dp(17), dp(14));
    b.setBackground(bg(WHITE, 22));
    LinearLayout.LayoutParams p = box(-1, -2);
    p.setMargins(0, dp(13), 0, 0);
    root.addView(b, p);
    return b;
  }

  void title(LinearLayout b, String name, String link, Runnable go) {
    LinearLayout l = stack(true);
    TextView t = text(name, 18, INK);
    bold(t);
    l.addView(t, flex());
    if (link != null) {
      TextView r = text(link, 14, BLUE);
      r.setMinHeight(dp(38));
      r.setGravity(Gravity.CENTER);
      l.addView(r);
      click(r, go);
    }
    b.addView(l);
  }

  void gap(LinearLayout row, int d) {
    row.addView(new Space(this), box(dp(d), dp(d)));
  }

  void line(LinearLayout b) {
    View v = new View(this);
    v.setBackgroundColor(0xffeef1f7);
    LinearLayout.LayoutParams p = box(-1, dp(1));
    p.setMargins(0, dp(6), 0, dp(6));
    b.addView(v, p);
  }

  interface Toggle {
    void update(boolean value);
  }

  Switch toggle(boolean on, String label, Toggle change) {
    Switch sw = new Switch(this);
    sw.setChecked(on);
    sw.setContentDescription(label);
    sw.setMinHeight(dp(44));
    sw.setOnCheckedChangeListener(
        (v, yes) -> {
          change.update(yes);
          save();
        });
    return sw;
  }

  void item(LinearLayout b, String name, String desc, View end, Runnable action) {
    LinearLayout row = stack(true), col = stack(false);
    col.setPadding(0, dp(6), dp(8), dp(6));
    TextView t = text(name, 16, INK);
    bold(t);
    col.addView(t);
    if (desc != null) col.addView(text(desc, 13, MUTE));
    row.addView(col, flex());
    row.addView(end);
    b.addView(row);
    if (action != null) click(row, action);
  }

  void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }

  void confirm(String title, String body, String ok, Runnable fn) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(body)
        .setNegativeButton("取消", null)
        .setPositiveButton(ok, (d, i) -> fn.run())
        .show();
  }

  void show(String title, String message) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton("知道了", null)
        .show();
  }

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    updates = new Updates(this, b);
    inSettings = b != null && b.getBoolean("settings");
    screen = stack(false);
    top = stack(true);
    top.setPadding(dp(16), dp(12), dp(16), dp(4));
    screen.addView(top, box(-1, -2));
    scroll = new ScrollView(this);
    scroll.setId(R.id.plan_scroll);
    root = stack(false);
    root.setPadding(dp(16), 0, dp(16), dp(36));
    scroll.addView(root);
    screen.addView(scroll, box(-1, -1));
    setContentView(screen);
    Store.prefs(this).registerOnSharedPreferenceChangeListener(observer);
  }

  @Override
  public void onResume() {
    super.onResume();
    foreground = true;
    SharedPreferences p = Store.prefs(this);
    if (p.getLong("run", 0) != 0 && p.getLong("until", 0) < System.currentTimeMillis())
      Alarm.cancel(this, "任务已过期");
    if (p.getBoolean("on", false) && p.getLong("next", 0) == 0) Alarm.schedule(this);
    render();
    updates.onResume();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    state.putBoolean("settings", inSettings);
    updates.save(state);
    super.onSaveInstanceState(state);
  }

  @Override
  public void onPause() {
    foreground = false;
    super.onPause();
  }

  @Override
  public void onDestroy() {
    updates.close();
    Store.prefs(this).unregisterOnSharedPreferenceChangeListener(observer);
    h.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  void refresh() {
    h.removeCallbacksAndMessages(null);
    h.postDelayed(
        () -> {
          if (foreground) render();
        },
        100);
  }

  void save() {
    if (a.enabled && a.validate() != null) {
      a.enabled = false;
      toast("计划已暂停 · " + a.validate());
    }
    Store.save(this, a);
    Alarm.schedule(this);
    refresh();
  }

  void navigate(boolean settings) {
    if (inSettings == settings) return;
    inSettings = settings;
    scroll.scrollTo(0, 0);
    render();
  }

  @Override
  public void onBackPressed() {
    if (inSettings) navigate(false);
    else super.onBackPressed();
  }

  TextView navLink(String label, Runnable action) {
    TextView v = text(label, 16, BLUE);
    v.setMinWidth(dp(60));
    v.setMinHeight(dp(48));
    v.setGravity(Gravity.CENTER);
    click(v, action);
    return v;
  }

  void render() {
    a = Store.load(this);
    SharedPreferences p = Store.prefs(this);
    top.removeAllViews();
    root.removeAllViews();
    if (inSettings) renderSettings(p);
    else renderHome(p);
  }

  void renderHome(SharedPreferences p) {
    ImageView mark = new ImageView(this);
    mark.setImageResource(R.drawable.mark);
    top.addView(mark, box(dp(35), dp(35)));
    gap(top, 10);
    TextView brand = text("朝夕打卡", 22, INK);
    bold(brand);
    top.addView(brand, flex());
    TextView settings = navLink("设置", () -> navigate(true));
    settings.setBackground(bg(PALE, 16));
    settings.setMinWidth(dp(76));
    top.addView(settings);
    LinearLayout hero = card();
    GradientDrawable gradient =
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {0xff132952, 0xff2753ae});
    gradient.setCornerRadius(dp(22));
    hero.setBackground(gradient);
    hero.setPadding(dp(20), dp(20), dp(20), dp(20));
    long next = p.getLong("next", 0), opening = p.getLong("open", 0);
    boolean busy = p.getLong("run", 0) != 0;
    boolean ready = Store.installed(this) && DingService.live != null && Alarm.exact(this);
    String issue = a.validate();
    boolean scheduled = a.enabled && next > 0;
    String status =
        busy
            ? "正在执行"
            : !a.enabled
                ? issue == null ? "计划已暂停" : "尚未开启"
                : !ready || !scheduled ? "请检查权限" : "计划运行中";
    hero.addView(text("●  " + status, 14, busy || scheduled && ready ? 0xff91f4d5 : 0xffffd89b));
    gap(hero, 9);
    String headline;
    String detail;
    if (scheduled) {
      headline = Store.when(next, "M 月 d 日   HH:mm:ss");
      detail =
          opening > 0 && opening < next
              ? "下次签到  ·  预计 " + Store.when(opening, "HH:mm:ss") + " 打开钉钉"
              : "下次执行  ·  " + taskLabel();
    } else if (busy) {
      headline = "任务进行中";
      detail = "结束后可在下方查看执行记录";
    } else if (issue != null) {
      headline = "暂无执行计划";
      detail = "请先选择执行日期".equals(issue) ? "点右上角「设置」选择执行日期和时间" : issue;
    } else {
      headline = a.enabled ? "暂无下次执行时间" : "计划已就绪";
      detail = a.enabled ? "请在「设置」中检查手机权限" : taskLabel() + "  ·  开启后按计划执行";
    }
    TextView big = text(headline, 25, WHITE);
    bold(big);
    hero.addView(big);
    hero.addView(text(detail, 14, 0xffd7e4ff));
    if (busy || a.enabled || issue == null) {
      gap(hero, 14);
      hero.addView(
          button(busy ? "停止本次任务" : a.enabled ? "暂停计划" : "开启计划", false, () -> controlPlan(busy)),
          box(-1, -2));
    }
    LinearLayout b = card();
    String logs = p.getString("log", "");
    title(b, "执行记录", logs.isEmpty() ? null : "全部记录  ›", this::history);
    if (logs.isEmpty()) {
      gap(b, 24);
      ImageView empty = new ImageView(this);
      empty.setImageResource(R.drawable.empty_history);
      b.addView(empty, box(-1, dp(78)));
      gap(b, 10);
      TextView hint = text("暂无执行记录", 15, MUTE);
      hint.setGravity(Gravity.CENTER);
      b.addView(hint);
      gap(b, 24);
      return;
    }
    int shown = 0;
    for (String entry : logs.split("\n")) {
      if (shown == 3) break;
      if (shown++ > 0) line(b);
      String[] fields = entry.split("  ", 2);
      if (fields.length == 2) b.addView(text(fields[0], 13, MUTE));
      b.addView(text(fields[fields.length - 1], 15, INK));
    }
  }

  String taskLabel() {
    return a.clock ? (a.group ? "极速打卡和群签到" : "极速打卡") : "群签到";
  }

  void controlPlan(boolean stopTask) {
    if (stopTask) {
      Alarm.cancel(this, "手动停止");
      return;
    }
    if (Store.prefs(this).getLong("run", 0) != 0) {
      render();
      return;
    }
    if (a.enabled) {
      a.enabled = false;
      save();
      return;
    }
    if (a.validate() != null || !prerequisites()) return;
    confirm(
        "开启定时任务",
        summary() + "\n\n打开钉钉可能触发已开通的极速打卡。请确认符合所在组织的考勤要求。",
        "开启",
        () -> {
          a.enabled = true;
          save();
        });
  }

  void renderSettings(SharedPreferences p) {
    top.addView(navLink("‹ 首页", () -> navigate(false)));
    TextView heading = text("设置", 20, INK);
    heading.setGravity(Gravity.CENTER);
    bold(heading);
    top.addView(heading, flex());
    top.addView(navLink("使用说明", this::help));
    LinearLayout version = card();
    title(version, "朝夕打卡  v" + BuildConfig.VERSION_NAME, "检查更新", updates::check);
    LinearLayout b = card();
    title(b, "执行日期", "编辑日期  ›", this::dates);
    String mask = Plan.days(a.masks[0]);
    int count = 0;
    for (int m = 1; m <= 12; m++) if (a.masks[m] != -1) count++;
    b.addView(text(mask.equals("未选择") ? "尚未选择通用日期" : "每月 " + mask, 16, BLUE));
    b.addView(
        text(
            count == 0
                ? "按月重复，自动跳过当月不存在的日期"
                : count + " 个月单独设置，本月" + Plan.days(a.mask(LocalDate.now().getMonthValue())),
            13,
            MUTE));
    click(b, this::dates);
    b = card();
    title(b, "每日时段", null, null);
    for (int i = 0; i < 2; i++) {
      int j = i;
      if (i == 1) line(b);
      LinearLayout row = stack(true);
      TextView time = text(Plan.time(a.minutes[i]), 27, a.active[i] ? BLUE : MUTE);
      bold(time);
      time.setMinHeight(dp(54));
      time.setGravity(Gravity.CENTER_VERTICAL);
      click(time, () -> chooseTime(j));
      row.addView(time, flex());
      TextView edit = text("改时间", 13, BLUE);
      edit.setMinHeight(dp(44));
      edit.setGravity(Gravity.CENTER);
      click(edit, () -> chooseTime(j));
      row.addView(edit);
      gap(row, 10);
      row.addView(toggle(a.active[i], "时段 " + (i + 1), v -> a.active[j] = v));
      b.addView(row);
      LinearLayout line = stack(true);
      CheckBox rnd = new CheckBox(this);
      rnd.setText("5 分钟内随机");
      rnd.setTextSize(14);
      rnd.setTextColor(INK);
      rnd.setChecked(a.random[i]);
      rnd.setEnabled(a.active[i]);
      rnd.setMinHeight(dp(42));
      line.addView(rnd, flex());
      rnd.setOnCheckedChangeListener(
          (v, yes) -> {
            a.random[j] = yes;
            save();
          });
      line.addView(text(a.random[i] ? a.range(i) : "固定时间", 13, MUTE));
      b.addView(line);
    }
    b.addView(text("每个随机时段每天抽取一次。开启群签到时，会在时段内预留时间打开钉钉和定位。", 13, MUTE));
    b = card();
    title(b, "执行内容", null, null);
    item(b, "极速打卡", "打开钉钉，等待打卡提示", toggle(a.clock, "极速打卡", v -> a.clock = v), null);
    line(b);
    item(b, "群签到", "签到结束后自动返回消息页", toggle(a.group, "群签到", v -> a.group = v), null);
    if (a.group) {
      item(
          b,
          "目标群",
          a.name.isEmpty() ? "请输入群聊完整名称并置顶" : a.name,
          text("编辑  ›", 14, BLUE),
          this::groupName);
      boolean calibrated = p.contains("point");
      item(
          b,
          "签到按钮",
          calibrated ? "已校准，点击此行可清除" : "优先识别文字，识别失败再校准",
          text("校准  ›", 14, BLUE),
          () -> {
            if (!calibrated) trial(true);
            else
              new AlertDialog.Builder(this)
                  .setTitle("签到按钮")
                  .setItems(
                      new String[] {"重新校准", "清除校准，使用文字识别"},
                      (d, i) -> {
                        if (i == 0) trial(true);
                        else {
                          p.edit().remove("point").apply();
                          render();
                        }
                      })
                  .show();
          });
    }
    gap(b, 8);
    b.addView(button("试跑路线 · 不提交群签到", false, () -> trial(false)), box(-1, -2));
    b.addView(text("打开钉钉就可能触发极速打卡，试跑和校准时也一样。", 13, MUTE));
    b = card();
    title(b, "手机设置", null, null);
    item(
        b,
        "无障碍服务",
        DingService.live != null ? "已连接，仅任务期间处理界面" : "允许查找群聊和操作签到按钮",
        text(DingService.live == null ? "去开启  ›" : "已连接", 14, DingService.live == null ? BLUE : OK),
        this::access);
    line(b);
    item(b, "启动与后台运行", "允许自启动、后台弹出界面、锁屏显示，应用智能省电选无限制", text("去设置  ›", 14, BLUE), this::details);
    line(b);
    item(b, "锁屏密码", Vault.status(this), text("设置  ›", 14, BLUE), () -> Vault.configure(this));
    if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
      item(
          b,
          "任务通知",
          "接收试跑和执行结果",
          text("去开启  ›", 14, BLUE),
          () ->
              startActivity(
                  new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                      .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
    }
    if (!Alarm.exact(this)) item(b, "闹钟权限", "定时执行需要权限", text("去开启  ›", 14, BLUE), this::exact);
  }

  void chooseTime(int i) {
    new TimePickerDialog(
            this,
            (v, hour, min) -> {
              a.minutes[i] = hour * 60 + min;
              save();
            },
            a.minutes[i] / 60,
            a.minutes[i] % 60,
            true)
        .show();
  }

  void groupName() {
    EditText e = new EditText(this);
    e.setSingleLine();
    e.setText(a.name);
    e.setHint("与消息列表完全一致");
    e.setSelectAllOnFocus(true);
    e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(100)});
    LinearLayout pad = stack(false);
    pad.setPadding(dp(20), dp(8), dp(20), 0);
    pad.addView(e);
    new AlertDialog.Builder(this)
        .setTitle("目标群名称")
        .setView(pad)
        .setPositiveButton(
            "保存",
            (d, i) -> {
              a.name = e.getText().toString().trim();
              save();
            })
        .setNegativeButton("取消", null)
        .show();
  }

  void dates() {
    int[] masks = a.masks.clone();
    LinearLayout pad = stack(false);
    pad.setPadding(dp(12), dp(8), dp(12), 0);
    Spinner m = new Spinner(this);
    String[] names = new String[13];
    names[0] = "每月通用";
    for (int i = 1; i <= 12; i++) names[i] = i + " 月单独设置";
    m.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
    pad.addView(m, box(-1, dp(45)));
    LinearLayout grid = stack(false);
    pad.addView(grid);
    TextView hint = text("", 13, MUTE);
    pad.addView(hint);
    LinearLayout ops = stack(true);
    pad.addView(ops);
    class CalendarGrid {
      void draw() {
        int month = Math.max(0, m.getSelectedItemPosition());
        int valid = Plan.valid(month),
            current = (masks[month] < 0 ? masks[0] : masks[month]) & valid;
        grid.removeAllViews();
        ops.removeAllViews();
        for (int row = 0; row < 5; row++) {
          LinearLayout week = stack(true);
          grid.addView(week);
          for (int col = 1; col <= 7; col++) {
            int d = row * 7 + col;
            LinearLayout.LayoutParams params = flex();
            params.height = dp(42);
            params.setMargins(dp(1), dp(2), dp(1), dp(2));
            if (d > 31 || (valid & Plan.bit(d)) == 0) {
              week.addView(new Space(MainActivity.this), params);
              continue;
            }
            boolean on = (current & Plan.bit(d)) != 0;
            TextView tag = text("" + d, 15, on ? WHITE : INK);
            tag.setGravity(Gravity.CENTER);
            tag.setBackground(bg(on ? BLUE : 0xfff1f4fa, 10));
            tag.setContentDescription(d + " 日" + (on ? " 已选" : " 未选"));
            tag.setSelected(on);
            click(
                tag,
                () -> {
                  masks[month] = current ^ Plan.bit(d);
                  draw();
                });
            week.addView(tag, params);
          }
        }
        hint.setText(
            (month == 0 ? "按月重复" : masks[month] < 0 ? "跟随通用" : "每年重复")
                + "  ·  "
                + Plan.days(current));
        gap(ops, 1);
        ops.addView(
            button(
                "全选",
                false,
                () -> {
                  masks[month] = valid;
                  draw();
                }),
            flex());
        gap(ops, 5);
        ops.addView(
            button(
                "清空",
                false,
                () -> {
                  masks[month] = 0;
                  draw();
                }),
            flex());
        gap(ops, 5);
        if (month != 0)
          ops.addView(
              button(
                  "跟随通用",
                  false,
                  () -> {
                    masks[month] = -1;
                    draw();
                  }),
              flex());
        else
          ops.addView(
              button(
                  "反选",
                  false,
                  () -> {
                    masks[month] = valid ^ current;
                    draw();
                  }),
              flex());
      }
    }
    CalendarGrid ui = new CalendarGrid();
    ui.draw();
    m.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            ui.draw();
          }

          public void onNothingSelected(AdapterView<?> p) {}
        });
    ScrollView sc = new ScrollView(this);
    sc.addView(pad);
    new AlertDialog.Builder(this)
        .setTitle("选择执行日期")
        .setView(sc)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "保存",
            (d, i) -> {
              System.arraycopy(masks, 0, a.masks, 0, 13);
              save();
            })
        .show();
  }

  void history() {
    String log = Store.prefs(this).getString("log", "");
    show("最近 80 条记录", log.isEmpty() ? "暂无记录" : log.replace("\n", "\n\n"));
  }

  void help() {
    show(
        "首次设置",
        "1. 登录钉钉，确认已开启极速打卡。允许钉钉定位，置顶目标群，把「群签到」放在群聊底栏。使用唯一的群名。\n\n"
            + "2. 在本应用设置日期、时间和任务。所有启用任务共用日期和时段。\n\n"
            + "3. 允许无障碍、自启动、后台弹出、锁屏显示及通知，应用智能省电设为无限制。\n\n"
            + "4. 试跑会打开钉钉，但不会提交群签到。按钮识别失败时再点校准，待蓝色提示条出现后点按钮中心。校准只在本机记录位置和颜色。\n\n"
            + "5. 返回首页，点「开启计划」。锁屏或重启后请核对首次执行，遇到拍照、验证或定位异常请手动处理。结果以钉钉为准。");
  }

  String summary() {
    StringBuilder s = new StringBuilder(a.clock && !a.group ? "打开钉钉触发极速打卡" : taskLabel());
    if (a.group) s.append("\n目标群　").append(a.name);
    for (int i = 0; i < 2; i++)
      if (a.active[i]) s.append("\n").append(a.range(i)).append(a.random[i] ? " 内随机" : " 启动");
    return s.toString();
  }

  void details() {
    startActivity(
        new Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + getPackageName())));
  }

  void exact() {
    if (Build.VERSION.SDK_INT >= 31)
      startActivity(
          new Intent(
              Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
              Uri.parse("package:" + getPackageName())));
  }

  void access() {
    confirm(
        "无障碍服务",
        "仅在执行时读取钉钉页面、点击按钮。校准模式会短暂读取屏幕以核对颜色，不保留截图。若单独启用锁屏输入，还会操作系统解锁界面。请在已下载的服务中选择「朝夕打卡」。",
        "前往设置",
        () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
  }

  boolean prerequisites() {
    if (!Store.installed(this)) {
      toast("未找到钉钉，请安装并登录");
      return false;
    }
    if (DingService.live == null) {
      access();
      return false;
    }
    if (!Alarm.exact(this)) {
      exact();
      return false;
    }
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 6);
      return false;
    }
    return true;
  }

  void trial(boolean teach) {
    if (a.group && a.name.isEmpty()) {
      groupName();
      return;
    }
    if (!a.group && !a.clock) {
      toast("请至少选择一种任务");
      return;
    }
    if (!prerequisites()) return;
    confirm(
        teach ? "校准签到按钮" : "试跑路线",
        "现在会打开钉钉，可能触发极速打卡。不会提交群签到。"
            + (teach ? "\n\n请等顶部出现蓝色校准提示，再点已完成定位的签到按钮中心。将保存按钮位置和 25 个颜色采样点，不保存截图。" : ""),
        "继续",
        () -> {
          long now = System.currentTimeMillis();
          Alarm.begin(this, teach ? Alarm.TEACH : Alarm.TEST, now, now + 130000);
        });
  }
}
