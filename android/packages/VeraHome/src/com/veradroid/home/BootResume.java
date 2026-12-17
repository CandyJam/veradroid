package com.veradroid.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * 启动后直接回到上次在读的应用（设置 → 回到 Kindle 与电源）。
 *
 * 冷启动（重启 Kindle 之后、“回到 Kindle”选了关闭、更新系统之后）每次都先停在桌面，再点一次微信读书才能接着读。
 * 打开这项后：系统开机完成时直接打开最后在用的阅读应用（“继续阅读认哪些应用”里的那些），从书库点一下 VeraDroid 就接着读。
 * 从冻结恢复不受影响（本来就回到原来的界面）。
 *
 * 最后在用哪个阅读应用：HostService 每次前台切换时记下（从微信读书直接退回 Kindle、没经过桌面也记得到）。
 */
final class BootResume {
    static final String KEY_ON = "boot_last";
    static final String KEY_PKG = "boot_pkg";

    private BootResume() { }

    /** HostService 的前台切换：是阅读应用就记下来（只在变了时写）。 */
    static void noteForeground(Context c, String pkg) {
        if (pkg == null || pkg.equals(c.getPackageName())) return;
        try {
            if (!BlocksCards.readers(c).contains(pkg)) return;
            SharedPreferences sp = Store.prefs(c, "home");
            if (!pkg.equals(sp.getString(KEY_PKG, null))) sp.edit().putString(KEY_PKG, pkg).apply();
        } catch (Throwable ignored) { }
    }

    /** 开机完成（BOOT_COMPLETED，每次 Android 启动一次）：开着这项、新手引导看过了、应用还在，就打开它。 */
    static void onBootCompleted(Context c) {
        try {
            SharedPreferences sp = Store.prefs(c, "home");
            if (!sp.getBoolean(KEY_ON, false)) return;
            if (sp.getInt(UiMode.KEY_CHOSEN, 0) < UiMode.CUR_VER) return;   // 第一次用：先让新手引导出来
            String pkg = sp.getString(KEY_PKG, null);
            if (pkg == null) return;
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return;   // 卸载 / 停用了
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            android.util.Log.i("VeraHome", "boot resume: " + pkg);
        } catch (Throwable t) { android.util.Log.w("VeraHome", "boot resume: " + t); }
    }
}
