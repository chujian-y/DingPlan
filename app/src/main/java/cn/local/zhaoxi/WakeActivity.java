package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class WakeActivity extends Activity {
  private long token;
  private boolean requested;

  @Override
  protected void onCreate(Bundle b) {
    super.onCreate(b);
    token = getIntent().getLongExtra("run", 0);
    if (!valid()) {
      finish();
      return;
    }
    setTurnScreenOn(true);
    setShowWhenLocked(true);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    TextView t = new TextView(this);
    t.setGravity(Gravity.CENTER);
    t.setTextSize(21);
    t.setTextColor(0xff254fbb);
    t.setText("朝夕打卡\n正在打开钉钉…");
    setContentView(t);
  }

  boolean valid() {
    SharedPreferences p = Store.prefs(this);
    return token != 0
        && token == p.getLong("run", 0)
        && System.currentTimeMillis() < p.getLong("until", 0);
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (!valid()) {
      finish();
      return;
    }
    if (requested) return;
    requested = true;
    getWindow()
        .getDecorView()
        .postDelayed(
            () -> {
              if (!valid() || isFinishing()) {
                finish();
                return;
              }
              KeyguardManager k = getSystemService(KeyguardManager.class);
              if (!k.isKeyguardLocked()) {
                launch();
                return;
              }
              DingService svc = DingService.live;
              boolean secure = k.isDeviceLocked() && k.isKeyguardSecure();
              if (secure && (!Vault.enabled(this) || svc == null || svc.mode != Alarm.NORMAL)) {
                stop("请先手动解锁手机");
                return;
              }
              if (secure) {
                svc.unlock = new OwnerUnlock(svc);
                svc.h.postDelayed(svc.unlock::start, 1400);
                svc.h.postDelayed(
                    () -> {
                      if (valid() && k.isDeviceLocked()) stop("未解锁，自动输入已暂停，请手动检查");
                    },
                    12000);
              }
              try {
                k.requestDismissKeyguard(
                    this,
                    new KeyguardManager.KeyguardDismissCallback() {
                      public void onDismissSucceeded() {
                        if (!valid() || isFinishing()) return;
                        if (secure && svc.token == token && !k.isDeviceLocked()) {
                          Vault.confirmed(WakeActivity.this);
                          svc.relock = true;
                        }
                        launch();
                      }

                      public void onDismissCancelled() {
                        stop("锁屏未解除");
                      }

                      public void onDismissError() {
                        if (!k.isKeyguardLocked()) launch();
                        else stop("系统限制解锁");
                      }
                    });
              } catch (RuntimeException e) {
                stop("无法请求系统解除锁屏");
              }
            },
            380);
  }

  void stop(String why) {
    Alarm.finish(this, token, "本次未执行", why);
    finish();
  }

  void launch() {
    if (!valid() || isFinishing()) {
      finish();
      return;
    }
    if (DingService.live == null) {
      stop("无障碍服务已停止");
      return;
    }
    Intent i = getPackageManager().getLaunchIntentForPackage(Plan.PKG);
    if (i == null) {
      stop("未安装钉钉");
      return;
    }
    try {
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      DingService.live.startFlow(token);
      startActivity(i);
      finish();
    } catch (RuntimeException e) {
      stop("无法启动钉钉");
    }
  }
}
