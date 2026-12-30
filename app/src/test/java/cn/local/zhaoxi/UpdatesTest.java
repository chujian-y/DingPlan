package cn.local.zhaoxi;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Bundle;
import androidx.core.content.FileProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class UpdatesTest {
  static final String SUM = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
  static final int FUTURE = BuildConfig.VERSION_CODE + 1;
  Context c;

  @Before
  public void init() {
    c = RuntimeEnvironment.getApplication();
    Store.prefs(c).edit().clear().commit();
  }

  JSONObject data() throws Exception {
    return new JSONObject()
        .put("packageName", BuildConfig.APPLICATION_ID)
        .put("versionCode", FUTURE)
        .put("versionName", "2.0.0")
        .put("minSdk", 30)
        .put("size", 3)
        .put("notes", "示例更新")
        .put("sha256", SUM);
  }

  UpdateClient.Release release() throws Exception {
    return new UpdateClient.Release(data().toString());
  }

  ByteArrayInputStream stream(String s) {
    return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  public void onlyHigherVersionCodesUseUpgradeFlow() throws Exception {
    var r = UpdateClient.parse(stream(data().toString()));
    assertTrue(r.newer(FUTURE - 1));
    assertFalse(r.newer(FUTURE));
    assertFalse(r.newer(FUTURE + 1));
    assertEquals("/DingPlan-v2.0.0.apk", r.path());
  }

  @Test
  public void invalidMetadataIsRejected() throws Exception {
    for (var j :
        new JSONObject[] {
          data().put("size", 0),
          data().put("versionCode", 1.5),
          data().put("versionName", "../other"),
          data().put("sha256", ""),
          data().put("packageName", "different.app"),
          data().put("url", "https://other.invalid"),
          data().put("size", UpdateClient.MAX_APK + 1),
          data().put("versionCode", "100")
        }) {
      assertThrows(UpdateClient.Invalid.class, () -> UpdateClient.parse(stream(j.toString())));
    }
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.parse(new ByteArrayInputStream(new byte[UpdateClient.MAX_INDEX + 1])));
  }

  @Test
  public void binaryMustMatchSizeAndDigest() throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    AtomicInteger progress = new AtomicInteger();
    UpdateClient.copyVerified(stream("abc"), out, release(), progress::set);
    assertEquals("abc", out.toString("UTF-8"));
    assertEquals(100, progress.get());
    for (String input : new String[] {"ab", "abcd", "abd"})
      assertThrows(
          UpdateClient.Invalid.class,
          () -> UpdateClient.copyVerified(stream(input), out, release(), progress::set));
  }

  private PackageInfo pkg(int code, String name) {
    PackageInfo p = new PackageInfo();
    p.packageName = BuildConfig.APPLICATION_ID;
    p.versionName = name;
    p.setLongVersionCode(code);
    return p;
  }

  @Test
  public void validateApkIdentityBeforeOpeningSystemInstaller() throws Exception {
    Signature[] trusted = {new Signature(new byte[] {1, 2, 3})};
    Signature[] foreign = {new Signature(new byte[] {3, 4, 5})};
    PackageInfo old = pkg(FUTURE - 1, "1.0.0"), next = pkg(FUTURE, "2.0.0");
    UpdateClient.validateIdentity(release(), old, next, trusted, trusted.clone());
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.validateIdentity(release(), old, next, trusted, foreign));
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.validateIdentity(release(), old, next, null, null));
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.validateIdentity(release(), next, next, trusted, trusted));
    next.versionName = "2.0.1";
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.validateIdentity(release(), old, next, trusted, trusted));
    next.versionName = "2.0.0";
    next.packageName = "other.app";
    assertThrows(
        UpdateClient.Invalid.class,
        () -> UpdateClient.validateIdentity(release(), old, next, trusted, trusted));
  }

  @Test
  public void installerGetsReadOnlyAccessToUpdateDirectory() throws Exception {
    UpdateClient.Release r = release();
    File f = r.file(c);
    Files.createDirectories(f.getParentFile().toPath());
    Files.write(f.toPath(), new byte[] {1, 2, 3});
    // Robolectric on Windows supplies a Windows File. AndroidX checks the root + '/'.
    // Retain the real canonical directory and model Android's last path separator.
    File platformFile =
        File.separatorChar == '/'
            ? f
            : new File(f.getPath()) {
              @Override
              public String getCanonicalPath() throws IOException {
                return getParentFile().getCanonicalPath() + "/" + getName();
              }
            };
    Intent i = Updates.installer(c, platformFile);
    assertEquals("/updates/" + f.getName(), i.getData().getPath());
    assertEquals(Intent.ACTION_VIEW, i.getAction());
    assertEquals("content", i.getData().getScheme());
    assertEquals("application/vnd.android.package-archive", i.getType());
    assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, i.getFlags());
    assertEquals(i.getData(), i.getClipData().getItemAt(0).getUri());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            FileProvider.getUriForFile(
                c, c.getPackageName() + ".updates", new File(c.getFilesDir(), "test")));
    Files.delete(f.toPath());
  }

  @Test
  public void userCanDeclineAndCurrentBuildNeedsNoInstall() throws Exception {
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = ctrl.get();
      Android11Test ui = new Android11Test();
      assertNull(ui.find(a.screen, "检查更新"));
      ui.find(a.screen, "设置").performClick();
      assertNotNull(ui.find(a.screen, "检查更新"));
      a.updates.offer(release());
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      assertEquals("下载并安装", dialog.getButton(-1).getText().toString());
      dialog.getButton(-2).performClick();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertNull(a.updates.task);
      a.updates.offer(
          new UpdateClient.Release(data().put("versionCode", BuildConfig.VERSION_CODE).toString()));
      assertEquals(
          "知道了", ShadowAlertDialog.getLatestAlertDialog().getButton(-1).getText().toString());
      assertNull(Shadows.shadowOf(a).getNextStartedActivity());
    }
  }

  @Test
  public void permissionDenialNeverInstallsOrRetries() throws Exception {
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = ctrl.get();
      Bundle b = new Bundle();
      b.putString(Updates.PENDING, release().raw);
      Updates u = new Updates(a, b);
      u.onResume();
      assertNull(u.pending);
      assertNull(u.task);
      assertNull(Shadows.shadowOf(a).getNextStartedActivity());
      u.close();
    }
  }

  @Test
  public void activeTaskBlocksNetworkRequest() {
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = ctrl.get();
      Store.prefs(a).edit().putLong("run", 100).commit();
      a.updates.check();
      assertNull(a.updates.task);
    }
  }
}
