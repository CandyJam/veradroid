package com.veradroid.home;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;

/**
 * 醒来后“碰一下”前台应用（FB-322 KPW4：休眠时冻住了微信读书，在手机上读了一段，醒来后进度不同步）。
 * 冻结 / 解冻不经过 Activity 的生命周期，应用不知道自己“回到了前台”，就不会去云端取进度。
 * 这个页面全透明、什么都不画，开起来马上关掉：前台应用因此走一遍 onPause → onResume，和用户切出去再切回来一样。
 * 由 HostService 在长时间休眠醒来后打开（只在前台是第三方应用时）。
 */
public class ResumeNudgeActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        overridePendingTransition(0, 0);
    }
    @Override protected void onResume() {
        super.onResume();
        new Handler().postDelayed(new Runnable() { @Override public void run() { finish(); overridePendingTransition(0, 0); } }, 150);
    }
}
