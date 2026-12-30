package cn.local.zhaoxi;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Metadata and binaries are fetched only from the HTTPS origin chosen at build time. */
final class UpdateClient {
  static final String INDEX = "/dingplan.json";
  static final int MAX_INDEX = 16 * 1024, MAX_APK = 64 * 1024 * 1024;

  static final class Invalid extends IOException {
    Invalid(String detail) {
      super(detail);
    }
  }

  static final class Release {
    final String name, sha256, notes, raw;
    final int code, size, minSdk;

    Release(String raw) throws Invalid {
      this.raw = raw;
      try {
        JSONObject j = new JSONObject(raw);
        code = integer(j, "versionCode", Integer.MAX_VALUE);
        size = integer(j, "size", MAX_APK);
        minSdk = integer(j, "minSdk", 1000);
        name = j.getString("versionName");
        sha256 = j.getString("sha256");
        notes = j.getString("notes").trim();
        if (!BuildConfig.APPLICATION_ID.equals(j.getString("packageName"))
            || !name.matches("[0-9]{1,5}([.][0-9]{1,5}){2}")
            || !sha256.matches("[0-9a-f]{64}")
            || notes.length() > 1000
            || j.has("url")
            || j.has("downloadUrl")) throw new JSONException("invalid");
      } catch (JSONException e) {
        throw new Invalid("服务器版本信息不完整或格式不正确。");
      }
    }

    private static int integer(JSONObject j, String key, int max) throws JSONException {
      Object o = j.get(key);
      if (!(o instanceof Integer) || (Integer) o <= 0 || (Integer) o > max)
        throw new JSONException(key);
      return (int) o;
    }

    String path() {
      return "/DingPlan-v" + name + ".apk";
    }

    boolean newer(long installed) {
      return code > installed;
    }

    File file(Context c) {
      return new File(new File(c.getCacheDir(), "updates"), code + "-" + sha256 + ".apk");
    }
  }

  static HttpsURLConnection open(String path) throws IOException {
    HttpsURLConnection con =
        (HttpsURLConnection) new URL(BuildConfig.UPDATE_ORIGIN + path).openConnection();
    con.setInstanceFollowRedirects(false);
    con.setUseCaches(false);
    con.setConnectTimeout(9000);
    con.setReadTimeout(15000);
    con.setRequestProperty("Accept-Encoding", "identity");
    con.setRequestProperty("Cache-Control", "no-cache");
    con.setRequestProperty("User-Agent", "DingPlan-Update");
    return con;
  }

  static Release check() throws IOException {
    HttpsURLConnection conn = open(INDEX);
    try {
      if (conn.getResponseCode() != 200) throw new Invalid("服务器没有返回可用的版本信息，请稍后重试。");
      try (InputStream stream = conn.getInputStream()) {
        return parse(stream);
      }
    } finally {
      conn.disconnect();
    }
  }

  static Release parse(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] b = new byte[2048];
    for (int n; (n = in.read(b)) != -1; ) {
      if (out.size() + n > MAX_INDEX) throw new Invalid("服务器版本信息过大。");
      out.write(b, 0, n);
    }
    return new Release(new String(out.toByteArray(), StandardCharsets.UTF_8));
  }

  static void copyVerified(InputStream in, OutputStream out, Release r, IntConsumer progress)
      throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[32768];
    int bytes = 0, percent = -1;
    for (int n; (n = in.read(buf)) != -1; ) {
      if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
      bytes += n;
      if (bytes > r.size) throw new Invalid("安装包大小异常，已停止下载。");
      digest.update(buf, 0, n);
      out.write(buf, 0, n);
      int next = (int) (bytes * 100L / r.size);
      if (next != percent) {
        percent = next;
        progress.accept(next);
      }
    }
    if (bytes != r.size) throw new Invalid("下载不完整，请重新检查更新。");
    StringBuilder hex = new StringBuilder();
    for (byte b : digest.digest()) hex.append(Integer.toHexString(256 + (b & 255)).substring(1));
    if (!r.sha256.contentEquals(hex)) throw new Invalid("安装包校验失败，已阻止安装。");
  }

  static void download(Context c, Release r, IntConsumer progress) throws Exception {
    if (!r.newer(BuildConfig.VERSION_CODE)) throw new Invalid("不能安装相同或更低的版本。");
    File dest = r.file(c);
    Files.createDirectories(dest.getParentFile().toPath());
    File partial = File.createTempFile("dingplan-", ".apk", dest.getParentFile());
    HttpsURLConnection conn = open(r.path());
    try {
      if (conn.getResponseCode() != 200) throw new Invalid("无法下载新版，请稍后再试。");
      if (conn.getContentLengthLong() != -1 && conn.getContentLengthLong() != r.size)
        throw new Invalid("服务器文件大小与版本信息不符。");
      try (InputStream in = conn.getInputStream();
          FileOutputStream out = new FileOutputStream(partial)) {
        copyVerified(in, out, r, progress);
        out.getFD().sync();
      }
      validateApk(c, partial, r);
      if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
      Files.move(
          partial.toPath(),
          dest.toPath(),
          StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
    } finally {
      conn.disconnect();
      Files.deleteIfExists(partial.toPath());
    }
  }

  static void checkCached(Context c, Release r) throws Exception {
    File apk = r.file(c);
    if (!apk.isFile()) throw new Invalid("安装包已被清理，请重新检查更新。");
    try (InputStream in = new FileInputStream(apk)) {
      copyVerified(
          in,
          new OutputStream() {
            public void write(int b) {}

            public void write(byte[] b, int off, int len) {}
          },
          r,
          v -> {});
    }
    validateApk(c, apk, r);
  }

  static void validateApk(Context c, File file, Release r) throws Exception {
    PackageManager pm = c.getPackageManager();
    PackageInfo current =
        pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
    PackageInfo candidate =
        pm.getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
    if (candidate == null || candidate.signingInfo == null || current.signingInfo == null)
      throw new Invalid("无法核对应用签名，已阻止安装。");
    validateIdentity(
        r,
        current,
        candidate,
        current.signingInfo.getApkContentsSigners(),
        candidate.signingInfo.getApkContentsSigners());
    if (candidate.applicationInfo == null
        || candidate.applicationInfo.minSdkVersion != r.minSdk
        || r.minSdk > android.os.Build.VERSION.SDK_INT) throw new Invalid("新版系统要求与当前设备不符。");
  }

  static void validateIdentity(
      Release r,
      PackageInfo current,
      PackageInfo candidate,
      Signature[] actual,
      Signature[] incoming)
      throws Invalid {
    if (!BuildConfig.APPLICATION_ID.equals(current.packageName)
        || !current.packageName.equals(candidate.packageName)
        || !r.newer(current.getLongVersionCode())
        || candidate.getLongVersionCode() != r.code
        || !r.name.equals(candidate.versionName)) throw new Invalid("安装包名称或版本不匹配，已阻止安装。");
    if (actual == null
        || actual.length != 1
        || actual[0] == null
        || !Arrays.equals(actual, incoming)) throw new Invalid("新版签名与当前应用不一致，已阻止安装。");
  }
}
