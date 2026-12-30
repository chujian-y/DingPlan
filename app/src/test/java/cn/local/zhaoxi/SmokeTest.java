package cn.local.zhaoxi;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SmokeTest {
  @Test
  public void boot() {
    Assert.assertEquals("cn.local.zhaoxi", RuntimeEnvironment.getApplication().getPackageName());
  }
}
