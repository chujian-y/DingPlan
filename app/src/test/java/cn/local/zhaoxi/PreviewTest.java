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
    try (var ctrl = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = ctrl.get();
      a.root.measure(
          View.MeasureSpec.makeMeasureSpec(786, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
      a.root.layout(0, 0, 786, a.root.getMeasuredHeight());
      Assert.assertTrue(a.root.getHeight() > 1600);
      Bitmap image = Bitmap.createBitmap(786, a.root.getHeight(), Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(image);
      canvas.drawColor(0xfff4f6fb);
      a.root.draw(canvas);
      File file = new File("build/reports/home.png");
      file.getParentFile().mkdirs();
      try (FileOutputStream stream = new FileOutputStream(file)) {
        Assert.assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
      }
    }
  }
}
