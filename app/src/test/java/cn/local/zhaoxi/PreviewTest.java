package cn.local.zhaoxi;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w393dp-h851dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PreviewTest {
  @Test
  public void fullLayout() throws Exception {
    Store.prefs(RuntimeEnvironment.getApplication()).edit().clear().commit();
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = ctrl.get();
      capture(a, "home");
      new Android11Test().find(a.screen, "设置").performClick();
      capture(a, "settings");
    }
  }

  void capture(MainActivity a, String name) throws IOException {
    a.screen.measure(
        View.MeasureSpec.makeMeasureSpec(786, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int height = a.screen.getMeasuredHeight();
    if (a.inSettings) Assert.assertTrue(height > 1600);
    else Assert.assertTrue(height > 600 && height < 1600);
    a.screen.layout(0, 0, 786, height);
    Bitmap image = Bitmap.createBitmap(786, height, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(image);
    canvas.drawColor(0xfff4f6fb);
    a.screen.draw(canvas);
    File file = new File("build/reports/" + name + ".png");
    file.getParentFile().mkdirs();
    try (FileOutputStream stream = new FileOutputStream(file)) {
      Assert.assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
    }
  }
}
