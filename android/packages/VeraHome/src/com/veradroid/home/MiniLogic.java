package com.veradroid.home;

/**
 * 角落小状态（Wi-Fi + 电量）的纯逻辑：没有 Android 类，JVM 能直接测（tests/mini-status-test.sh）。
 * 目标：墨水屏上只在“显示的东西真的变了”时才重画——电量每变 1%（以前按 5% 一档，和 Kindle 自己显示的对不上，#275）、Wi-Fi 三态、可选的分钟。
 */
final class MiniLogic {
    private MiniLogic() { }

    static final int WIFI_OFF = 0, WIFI_NOLINK = 1, WIFI_LINK = 2;
    static final int BT_OFF = 0, BT_ON = 1, BT_CONN = 2;
    static final int TOP_RIGHT = 0, TOP_LEFT = 1, BOTTOM_RIGHT = 2, BOTTOM_LEFT = 3;
    static final String[] POS_LABELS = { "右上角", "左上角", "右下角", "左下角" };
    static final int STEP = 1;
    static final String[] SIZE_LABELS = { "小", "标准", "大", "特大" };
    static final float[] SIZE_SCALE = { 0.85f, 1f, 1.3f, 1.6f };
    static float scale(int i) { return SIZE_SCALE[i < 0 || i >= SIZE_SCALE.length ? 1 : i]; }

    static int clampPos(int p) { return p < TOP_RIGHT || p > BOTTOM_LEFT ? TOP_RIGHT : p; }
    static boolean right(int pos) { return clampPos(pos) == TOP_RIGHT || clampPos(pos) == BOTTOM_RIGHT; }
    static boolean top(int pos) { return clampPos(pos) == TOP_RIGHT || clampPos(pos) == TOP_LEFT; }

    /** 显示的电量：按 STEP 往下取整（现在 STEP = 1，就是原数）；100 以上显示 100；读不到（<0）返回 -1。 */
    static int battStep(int pct) {
        if (pct < 0) return -1;
        if (pct >= 100) return 100;
        return pct / STEP * STEP;
    }

    /** Wi-Fi：宿主 status 里 wifi=0|1 是无线电开关，lanip 有地址才算连上。 */
    static int wifiState(String wifi, String lanip) {
        if ("0".equals(wifi)) return WIFI_OFF;
        return lanip != null && lanip.trim().length() > 0 ? WIFI_LINK : WIFI_NOLINK;
    }

    /** 蓝牙：宿主 status 里 bton=1 开着，btdev 非空算已连上设备。 */
    static int btState(String bton, String btdev) {
        if (!"1".equals(bton)) return BT_OFF;
        return btdev != null && btdev.trim().length() > 0 ? BT_CONN : BT_ON;
    }

    /** 画面签名：不一样才重画。clockMin < 0 = 不显示时间。 */
    static String signature(int wifi, int pct, boolean charging, int clockMin, int pos) {
        return wifi + "|" + battStep(pct) + "|" + (charging ? 1 : 0) + "|" + clockMin + "|" + clampPos(pos);
    }

    static String signature(int wifi, int bt, boolean btSup, int pct, boolean charging, int clockMin, int pos) {
        return signature(wifi, pct, charging, clockMin, pos) + "|" + (btSup ? bt : -1);
    }

    static boolean changed(String last, String now) { return last == null || !last.equals(now); }

    static String battText(int pct, boolean charging) {
        int s = battStep(pct);
        return s < 0 ? "" : s + "%" + (charging ? "+" : "");
    }

    /** 时间用的“分钟”：小时 * 60 + 分，用来比较（不显示时间时 -1）。 */
    static int clockMinute(boolean show, int hour, int minute) { return show ? hour * 60 + minute : -1; }
}
