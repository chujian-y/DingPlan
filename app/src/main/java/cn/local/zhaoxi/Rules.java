package cn.local.zhaoxi;

import java.util.regex.Pattern;

final class Rules {
  enum Result {
    FACE("需要本人验证", "请在钉钉内完成刷脸或拍照，再核对考勤记录"),
    LOCATION("位置需核对", "请确认本人在考勤范围内，并检查钉钉的定位权限"),
    BLOCKED("打卡受阻", "请在钉钉内检查登录、权限或打卡失败原因"),
    MANUAL("已到考勤页", "请本人完成打卡，并核对本次记录"),
    REVIEW("结果待核对", "未确认本次打卡成功，请查看钉钉考勤记录"),
    SUCCESS("收到打卡成功提示", "请以钉钉考勤记录为准");
    final String title, detail;

    Result(String title, String detail) {
      this.title = title;
      this.detail = detail;
    }
  }

  private static final Pattern SUCCESS =
      Pattern.compile("^(?:(?:上班|下班|极速|考勤)打卡(?:已)?成功|打卡成功|已成功打卡)(?:[！!，,。\\s].*)?$");
  private static final Pattern FACE =
      Pattern.compile(
          "人脸识别|人脸验证|人脸认证|人脸打卡|人脸核验|人脸采集|活体检测|活体识别|请.*刷脸|刷脸打卡|请.*眨眼|请.*正对.*镜头|请.*拍照|需要拍照|拍照打卡|请完成验证");
  private static final Pattern LOCATION =
      Pattern.compile(
          "(不在|超出|未进入|未在|未到达|尚未进入|已离开).{0,9}(考勤|打卡|地点|范围)|定位失败|定位异常|无法定位|获取位置失败|位置获取失败|未获取到位置|定位服务未开启|请开启定位|未开启定位|定位权限|无定位|位置异常|定位不在");
  private static final Pattern BLOCKED =
      Pattern.compile("打卡失败|打卡未成功|打卡异常|无法打卡|请先登录|重新登录|权限不足|禁止打卡|不允许打卡|网络异常|网络错误|人脸验证失败|识别失败");
  private static final Pattern LOADING = Pattern.compile("定位中|正在定位|获取位置中|正在获取位置|正在加载|加载中|打卡中");

  static boolean loading(String s) {
    return LOADING.matcher(s).find();
  }

  static boolean isClock(String text) {
    return SUCCESS.matcher(text).matches() && obstacle(text) == null;
  }

  static Result obstacle(String label) {
    if (LOCATION.matcher(label).find()) return Result.LOCATION;
    if (BLOCKED.matcher(label).find()) return Result.BLOCKED;
    if (FACE.matcher(label).find()) return Result.FACE;
    return null;
  }

  static Result obstacle(Frame f) {
    // A conversation preview is not a status returned by the attendance page.
    if (f.workTab() != null && !f.atWork()) return null;
    Result found = null;
    for (Frame.Item item : f.items) {
      Result next = obstacle(item.text);
      if (next == Result.LOCATION || next == Result.BLOCKED) return next;
      if (next != null) found = next;
    }
    return found;
  }

  enum Action {
    WAIT,
    OPEN_WORK,
    OPEN_ATTENDANCE,
    REVIEW,
    MANUAL
  }

  // The only possible clicks are navigation entries, each sent at most once.
  static final class Route {
    boolean workRequested, entryRequested;
    long lastClick, onPage = -1;

    Action next(Frame f, long elapsed, boolean enter) {
      if (f.draft || f.w >= f.h) return Action.REVIEW;
      if (f.attendancePage()) {
        entryRequested = true;
        if (onPage < 0) onPage = elapsed;
        if (!f.loading && elapsed - onPage >= 2600) return Action.MANUAL;
      }
      if (elapsed >= 18000 || (!enter && elapsed >= 8500)) return Action.REVIEW;
      if (f.loading || !enter || entryRequested || elapsed < 5000 || elapsed - lastClick < 1100)
        return Action.WAIT;
      if (f.atWork()) {
        workRequested = true;
        if (f.entry() == null) return Action.WAIT;
        entryRequested = true;
        lastClick = elapsed;
        return Action.OPEN_ATTENDANCE;
      }
      if (!workRequested && f.workTab() != null) {
        workRequested = true;
        lastClick = elapsed;
        return Action.OPEN_WORK;
      }
      return Action.WAIT;
    }
  }
}
