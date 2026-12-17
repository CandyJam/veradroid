package com.veradroid.home;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * 顶部留白（“应用优化”里的 TOPGAP，反馈 #388）：宿主（appprof.sh appprof_topgap_*）在这个应用到前台时用 overscan
 * 把屏幕顶上让出 N 像素，切走时复原，并把 N 写进 ctl/topgap（0 = 没让）。
 * 让出来的那一截没有窗口，SurfaceFlinger 填黑，墨水屏上就是一条黑边：这里在那一截盖一条白的（不接触摸、不拿焦点）。
 * 和 NavBarService 的老办法一样：TYPE_PHONE + FLAG_LAYOUT_IN_OVERSCAN，从屏幕真正的顶上绝对定位。
 */
final class TopGap {
    private static final String TAG = "VeraTopGap";
    private static View mask;
    private static int shown;

    private TopGap() { }

    /** 宿主写的 ctl/topgap：像素；读不到 / 不合理 = 0。 */
    static int read() {
        try {
            String s = SysUpdate.readLine(HostLink.CTL + "topgap");
            int v = s == null ? 0 : Integer.parseInt(s.trim());
            return v > 0 && v <= 600 ? v : 0;
        } catch (Throwable t) { return 0; }
    }

    /** 按 ctl/topgap 盖上 / 调高度 / 撤掉白条（主线程调用）。 */
    static void sync(Context c) { apply(c.getApplicationContext(), read()); }

    static void apply(Context c, int px) {
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;
        if (px <= 0) {
            if (mask != null) {
                try { wm.removeViewImmediate(mask); } catch (Throwable ignored) { }
                mask = null;
            }
            shown = 0;
            return;
        }
        if (mask != null && shown == px) return;
        android.util.DisplayMetrics real = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(real);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                real.widthPixels, px,
                WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_OVERSCAN,   // 这一截已经让给 overscan，必须能画进去
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = 0;
        lp.y = 0;
        lp.windowAnimations = 0;
        lp.setTitle("VeraTopGap");
        try {
            if (mask != null) {
                wm.updateViewLayout(mask, lp);
            } else {
                View v = new View(c);
                v.setBackgroundColor(Color.WHITE);
                wm.addView(v, lp);
                mask = v;
            }
            shown = px;
        } catch (Throwable t) {
            Log.w(TAG, "top gap mask failed: " + t);
            mask = null;
            shown = 0;
        }
    }
}
