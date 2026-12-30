package cn.local.zhaoxi;

import android.accessibilityservice.AccessibilityService.*;
import android.app.*;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.view.*;
import android.widget.*;

final class Calibration {
  static void teach(DingService s, Frame f) {
    FrameLayout layer = new FrameLayout(s);
    s.overlay = layer;
    TextView label = new TextView(s);
    label.setText("校准  ·  定位完成后，点签到按钮中心\n只记位置，不会提交。点这里取消");
    label.setGravity(Gravity.CENTER);
    label.setTextColor(Color.WHITE);
    label.setTextSize(16);
    label.setBackgroundColor(0xf5264680);
    label.setPadding(18, 34, 18, 34);
    label.setOnClickListener(v -> s.end("已取消校准"));
    layer.addView(label, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    String page = s.scope(f);
    layer.setOnTouchListener(
        (v, e) -> {
          if (e.getAction() != MotionEvent.ACTION_UP) return true;
          int x = (int) e.getRawX(), y = (int) e.getRawY();
          if (x < f.w * .12 || x > f.w * .88 || y < f.h * .23 || y > f.h * .94) {
            label.setText("请点页面中间的签到按钮\n点这里取消");
            return true;
          }
          s.dropOverlay();
          s.h.postDelayed(
              () -> {
                Frame current = s.frame();
                if (current == null
                    || !page.equals(s.scope(current))
                    || !current.signPage(s.window)
                    || current.loading
                    || current.blocked) {
                  s.stop("页面已变化，校准取消");
                  return;
                }
                sample(s, x, y, current, true);
              },
              550);
          return true;
        });
    WindowManager.LayoutParams lp =
        new WindowManager.LayoutParams(
            -1,
            -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT);
    s.getSystemService(WindowManager.class).addView(layer, lp);
  }

  static void sample(DingService s, int x, int y, Frame expected, boolean teaching) {
    long id = s.token;
    String page = s.scope(expected);
    s.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        s.getMainExecutor(),
        new TakeScreenshotCallback() {
          @Override
          public void onFailure(int error) {
            if (id == s.token) s.stop("系统不允许读取按钮颜色，未点击");
          }

          @Override
          public void onSuccess(ScreenshotResult shot) {
            try (HardwareBuffer buffer = shot.getHardwareBuffer()) {
              if (id != s.token || !s.alive()) return;
              Bitmap raw = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
              if (raw == null || raw.getWidth() != expected.w || raw.getHeight() != expected.h) {
                s.stop("画面尺寸不符");
                return;
              }
              Bitmap pixels = raw.copy(Bitmap.Config.ARGB_8888, false);
              raw.recycle();
              int[] colors = new int[25];
              int step = Math.max(3, expected.w / 35);
              int bright = 0;
              for (int i = 0; i < 25; i++) {
                int rgb = pixels.getPixel(x + (i % 5 - 2) * step, y + (i / 5 - 2) * step);
                colors[i] = rgb;
                if (Math.max(Color.red(rgb), Math.max(Color.green(rgb), Color.blue(rgb)))
                        - Math.min(Color.red(rgb), Math.min(Color.green(rgb), Color.blue(rgb)))
                    > 40) bright++;
              }
              pixels.recycle();
              if (bright < 9) {
                s.stop("未识别到彩色按钮，请等定位完成后再校准");
                return;
              }
              Frame fresh = s.frame();
              if (fresh == null
                  || !fresh.signPage(s.window)
                  || !page.equals(s.scope(fresh))
                  || fresh.blocked
                  || fresh.loading
                  || fresh.w != expected.w
                  || fresh.h != expected.h
                  || s.now() >= s.deadline
                  || s.getSystemService(KeyguardManager.class).isKeyguardLocked()) {
                s.stop("页面已变化，未操作");
                return;
              }
              if (teaching) {
                Rules.Point point = new Rules.Point(fresh.w, fresh.h, x, y, page, colors);
                Store.prefs(s).edit().putString("point", point.encode()).commit();
                s.end("已保存按钮位置和颜色，未提交");
                return;
              }
              if (fresh.find(n -> Rules.signed(n.text) || n.text.equals("已签到")) != null) {
                s.signWindow = fresh.windowId;
                s.returnToMessages("页面显示已签到，未重复点击", true);
                return;
              }
              if (!s.mark.matches(colors)) {
                s.stop("按钮颜色变化，未点击，请核对页面");
                return;
              }
              if (s.mode == Alarm.TEST) {
                s.end("按钮位置和颜色匹配，试跑未提交");
                return;
              }
              s.submit(fresh, null);
            } catch (RuntimeException e) {
              if (id == s.token) s.stop("无法校验按钮，未继续");
            }
          }
        });
  }
}
