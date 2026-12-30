package cn.local.zhaoxi;

import android.app.*;
import android.content.*;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.*;
import android.security.keystore.*;
import android.text.*;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Local, explicit opt-in. Never persist a plaintext credential or send it via the clipboard. */
final class Vault {
  private static final String NAME = "local_screen", KEY = "gate", READY = "armed";

  static boolean enabled(Context c) {
    return Store.prefs(c).getBoolean(READY, false) && Store.prefs(c).contains(KEY);
  }

  static String status(Context c) {
    if (enabled(c)) return "已开启 · 仅定时任务使用，失败自动暂停";
    return Store.prefs(c).contains(KEY) ? "上次未确认解锁，已暂停，请重新设置" : "关闭 · 无密码锁屏无需设置";
  }

  static void remove(Context c) {
    Store.prefs(c).edit().remove(KEY).remove(READY).commit();
    try {
      KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
      ks.load(null);
      ks.deleteEntry(NAME);
    } catch (Exception ignored) {
    }
  }

  static void configure(MainActivity a) {
    if (Store.prefs(a).contains(KEY)) {
      a.confirm(
          "关闭自动输入",
          "同时删除本机密文和加密密钥。",
          "关闭并删除",
          () -> {
            remove(a);
            a.render();
          });
      return;
    }
    if (!a.getSystemService(KeyguardManager.class).isDeviceSecure()) {
      a.show("无需设置", "当前没有安全锁屏，任务会请求系统直接解除滑动锁屏。");
      return;
    }
    a.confirm(
        "自动输入锁屏密码",
        "启用后，手机可能在无人看管时解锁。他人能在此期间接触手机内容。仅建议专用设备使用。\n\n"
            + "只在本机加密保存，任务结束会请求锁屏。仅适配系统提供的数字键盘或可编辑的密码框，不支持图案。系统限制操作时将停止。",
        "验证本人身份",
        () -> {
          BiometricPrompt p =
              new BiometricPrompt.Builder(a)
                  .setTitle("确认开启锁屏自动输入")
                  .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                  .build();
          p.authenticate(
              new CancellationSignal(),
              a.getMainExecutor(),
              new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                  if (!a.isFinishing() && !a.isDestroyed()) entry(a);
                }
              });
        });
  }

  private static EditText input(MainActivity a, String hint) {
    EditText t = new EditText(a);
    t.setHint(hint);
    t.setSingleLine();
    t.setInputType(
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    t.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
    t.setSaveEnabled(false);
    t.setLongClickable(false);
    t.setFilterTouchesWhenObscured(true);
    t.setFilters(new InputFilter[] {new InputFilter.LengthFilter(64)});
    return t;
  }

  static void entry(MainActivity a) {
    LinearLayout b = a.stack(false);
    b.setPadding(a.dp(22), a.dp(8), a.dp(22), 0);
    EditText first = input(a, "本机锁屏密码"), second = input(a, "再输入一次");
    b.addView(first);
    b.addView(second);
    AlertDialog d =
        new AlertDialog.Builder(a)
            .setTitle("仅保存在本机")
            .setView(b)
            .setPositiveButton("加密保存", null)
            .setNegativeButton("取消", null)
            .create();
    d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    d.setOnDismissListener(
        dialog -> {
          first.getText().clear();
          second.getText().clear();
        });
    d.show();
    d.getButton(-1)
        .setOnClickListener(
            v -> {
              Editable e = first.getText();
              if (e.length() < 4 || !TextUtils.equals(e, second.getText())) {
                second.setError("请确认两次相同，至少 4 位");
                return;
              }
              ByteBuffer tmp = StandardCharsets.UTF_8.encode(CharBuffer.wrap(e));
              byte[] plain = new byte[tmp.remaining()];
              tmp.get(plain);
              if (tmp.hasArray()) Arrays.fill(tmp.array(), (byte) 0);
              try {
                KeyGenerator gen =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                gen.init(
                    new KeyGenParameterSpec.Builder(
                            NAME, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, gen.generateKey());
                byte[] enc = cipher.doFinal(plain);
                String saved =
                    Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                        + "."
                        + Base64.encodeToString(enc, Base64.NO_WRAP);
                if (!Store.prefs(a).edit().putString(KEY, saved).putBoolean(READY, true).commit())
                  remove(a);
              } catch (Exception ex) {
                remove(a);
                a.toast("无法使用系统密钥库，未启用");
              } finally {
                Arrays.fill(plain, (byte) 0);
                d.dismiss();
                a.render();
              }
            });
  }

  // Disarm before the one allowed attempt, including on process death. Re-arm only after OS
  // confirmation.
  static char[] take(DingService s) {
    if (!enabled(s) || !s.alive() || s.mode != Alarm.NORMAL || !s.a.enabled) return null;
    SharedPreferences p = Store.prefs(s);
    if (!p.edit().putBoolean(READY, false).commit()) return null;
    try {
      String[] fields = p.getString(KEY, "").split("[.]");
      KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
      ks.load(null);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE,
          ks.getKey(NAME, null),
          new GCMParameterSpec(128, Base64.decode(fields[0], 0)));
      byte[] plain = cipher.doFinal(Base64.decode(fields[1], 0));
      try {
        CharBuffer buf = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(plain));
        char[] out = new char[buf.remaining()];
        buf.get(out);
        if (buf.hasArray()) Arrays.fill(buf.array(), '\0');
        return out;
      } finally {
        Arrays.fill(plain, (byte) 0);
      }
    } catch (Exception ex) {
      return null;
    }
  }

  static void confirmed(Context c) {
    if (Store.prefs(c).contains(KEY)) Store.prefs(c).edit().putBoolean(READY, true).commit();
  }
}
