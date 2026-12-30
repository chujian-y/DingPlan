package cn.local.zhaoxi;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.format.Formatter;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.util.concurrent.*;
import javax.net.ssl.SSLException;

final class Updates {
  static final String PENDING = "update_permission";
  final MainActivity activity;
  final ExecutorService executor = Executors.newSingleThreadExecutor();
  AlertDialog dialog;
  Future<?> task;
  String pending;
  Runnable resumed;
  int serial;

  Updates(MainActivity a, Bundle state) {
    activity = a;
    pending = state == null ? null : state.getString(PENDING);
  }

  void save(Bundle state) {
    if (pending != null) state.putString(PENDING, pending);
  }

  void cancel() {
    serial++;
    if (task != null) task.cancel(true);
    task = null;
    resumed = null;
    if (dialog != null) dialog.dismiss();
    dialog = null;
  }

  void close() {
    cancel();
    executor.shutdownNow();
  }

  void onResume() {
    if (resumed != null) {
      Runnable job = resumed;
      resumed = null;
      job.run();
      return;
    }
    if (pending == null) return;
    String json = pending;
    pending = null;
    if (!activity.getPackageManager().canRequestPackageInstalls()) {
      activity.show("未允许安装", "未修改当前应用。以后可以再点「检查更新」。");
      return;
    }
    try {
      UpdateClient.Release r = new UpdateClient.Release(json);
      if (r.newer(BuildConfig.VERSION_CODE)) work(r, true);
    } catch (UpdateClient.Invalid ex) {
      activity.show("请重新检查更新", ex.getMessage());
    }
  }

  boolean running() {
    if (Store.prefs(activity).getLong("run", 0) == 0) return false;
    activity.toast("任务正在执行，请结束后再更新");
    return true;
  }

  void check() {
    if (task != null || running()) return;
    if (BuildConfig.UPDATE_ORIGIN.isEmpty()) {
      activity.show("未设置更新服务器", "此构建未配置更新地址。请使用正式签名安装包。");
      return;
    }
    work(null, false);
  }

  void work(UpdateClient.Release release, boolean cached) {
    if (task != null || running()) return;
    boolean checking = release == null;
    int ticket = ++serial;
    LinearLayout content = activity.stack(false);
    content.setPadding(activity.dp(24), activity.dp(12), activity.dp(24), activity.dp(8));
    TextView detail =
        activity.text(
            checking
                ? "当前版本 " + BuildConfig.VERSION_NAME
                : cached ? "正在复核安装包" : "准备下载 " + release.name,
            14,
            MainActivity.MUTE);
    content.addView(detail);
    ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
    bar.setIndeterminate(checking || cached);
    bar.setMax(100);
    content.addView(bar);
    dialog =
        new AlertDialog.Builder(activity)
            .setTitle(checking ? "正在检查更新" : cached ? "检查安装包" : "正在下载新版")
            .setView(content)
            .setNegativeButton("取消", (d, i) -> cancel())
            .setOnCancelListener(d -> cancel())
            .show();
    Context c = activity.getApplicationContext();
    task =
        executor.submit(
            () -> {
              try {
                if (checking) {
                  UpdateClient.Release next = UpdateClient.check();
                  post(ticket, () -> offer(next));
                } else {
                  if (cached) UpdateClient.checkCached(c, release);
                  else
                    UpdateClient.download(
                        c,
                        release,
                        pct ->
                            activity.runOnUiThread(
                                () -> {
                                  if (ticket != serial || task == null) return;
                                  bar.setProgress(pct);
                                  detail.setText(pct == 100 ? "正在校验文件和签名…" : "已下载 " + pct + "%");
                                }));
                  post(ticket, () -> install(release));
                }
              } catch (Exception e) {
                String reason =
                    e instanceof UpdateClient.Invalid
                        ? e.getMessage()
                        : e instanceof SSLException
                            ? "无法验证服务器证书，请检查系统日期和网络。"
                            : "连接失败或文件不可用，请检查网络后重试。";
                post(ticket, () -> activity.show(checking ? "检查更新失败" : "更新未完成", reason));
              }
            });
  }

  private void post(int ticket, Runnable action) {
    activity.runOnUiThread(
        () -> {
          if (ticket != serial || activity.isFinishing() || activity.isDestroyed()) return;
          task = null;
          if (dialog != null) dialog.dismiss();
          dialog = null;
          if (activity.foreground) action.run();
          else resumed = action;
        });
  }

  void offer(UpdateClient.Release r) {
    if (!r.newer(BuildConfig.VERSION_CODE)) {
      activity.show("已是最新版本", "当前版本 " + BuildConfig.VERSION_NAME);
      return;
    }
    if (r.minSdk > Build.VERSION.SDK_INT) {
      activity.show("新版需要更高的系统版本", "请继续使用当前版本 " + BuildConfig.VERSION_NAME);
      return;
    }
    String details =
        BuildConfig.VERSION_NAME
            + "  →  "
            + r.name
            + "   ·   "
            + Formatter.formatFileSize(activity, r.size)
            + "\n\n"
            + r.notes
            + "\n\n下载后将核对文件和应用签名，最后由系统确认安装。";
    activity.confirm("发现新版本 " + r.name, details, "下载并安装", () -> work(r, false));
  }

  static Intent installer(Context c, java.io.File verifiedFile) {
    Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".updates", verifiedFile);
    Intent intent =
        new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive");
    intent.setClipData(ClipData.newRawUri("DingPlan", uri));
    return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  }

  void install(UpdateClient.Release verified) {
    if (running()) return;
    if (!activity.getPackageManager().canRequestPackageInstalls()) {
      activity.confirm(
          "允许安装更新",
          "已验证安装包。请在系统设置中允许「朝夕打卡」安装应用，返回后会继续。你也可以取消。",
          "前往设置",
          () -> {
            pending = verified.raw;
            try {
              activity.startActivity(
                  new Intent(
                      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                      Uri.parse("package:" + activity.getPackageName())));
            } catch (ActivityNotFoundException | SecurityException e) {
              pending = null;
              activity.show("未能打开系统设置", "请在手机设置里搜索「安装未知应用」，为朝夕打卡授权后重试。");
            }
          });
      return;
    }
    try {
      activity.startActivity(installer(activity, verified.file(activity)));
    } catch (ActivityNotFoundException | SecurityException | IllegalArgumentException e) {
      activity.show("无法打开安装界面", "请确认系统安装器可用，并允许朝夕打卡安装应用。");
    }
  }
}
