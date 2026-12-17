package com.veradroid.home;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.Map;

/**
 * 前光 / 暖光按时间自动调（功能清单 N6）。
 *
 * 白天、夜间各存一套“亮度 + 暖光”，用户在设置里先把灯调到满意，再点“把现在的灯光存成白天 / 夜间”。
 * 只在白天 ↔ 夜间切换的那一刻调一次（HostService 每 30 秒看一次，醒来时也看一次）：
 * 切换以后用户再手动改灯，到下一次切换前都不会被改回去。
 */
final class LightSchedule {
    private LightSchedule() { }

    private static final String P = "lightsched";
    private static long lastTick;

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(P, Context.MODE_PRIVATE); }

    static boolean on(Context c) { return sp(c).getBoolean("on", false); }
    static int dayStart(Context c) { return sp(c).getInt("day", 7 * 60); }
    static int nightStart(Context c) { return sp(c).getInt("night", 20 * 60); }

    static String hm(int m) { return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60); }

    /** 现在是夜间吗；key = 这一段开始的日期 + 段名，用来判断“这一段已经调过了” */
    private static String phaseKey(Context c, Calendar now) {
        int m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int d = dayStart(c), n = nightStart(c);
        boolean night;
        Calendar start = (Calendar) now.clone();
        if (d < n) {
            night = m < d || m >= n;
            if (night && m < d) start.add(Calendar.DAY_OF_YEAR, -1);   // 凌晨还算前一天晚上那一段
        } else {   // 白天跨过午夜（比如上夜班的人）
            night = m >= n && m < d;
            if (!night && m < n) start.add(Calendar.DAY_OF_YEAR, -1);
        }
        return (night ? "night" : "day") + "@" + start.get(Calendar.YEAR) + "-" + start.get(Calendar.DAY_OF_YEAR);
    }

    private static boolean isNight(String key) { return key.startsWith("night"); }

    /** HostService 每 30 秒、醒来时调：进入新的一段就把这一段的灯光调上去 */
    static void tick(Context c, boolean force) {
        long now = android.os.SystemClock.uptimeMillis();
        if (!force && now - lastTick < 55000L) return;
        lastTick = now;
        if (!on(c)) return;
        String key = phaseKey(c, Calendar.getInstance());
        SharedPreferences s = sp(c);
        if (key.equals(s.getString("applied", ""))) return;
        s.edit().putString("applied", key).apply();
        apply(c, isNight(key));
    }

    private static void apply(Context c, boolean night) {
        SharedPreferences s = sp(c);
        String w = night ? "n" : "d";
        int light = s.getInt(w + "_light", -1), warm = s.getInt(w + "_warm", -1);
        if (light < 0) {   // 没存过：给一套保守的默认值（白天弱冷光，夜间更暗更暖）
            Map<String, String> st = HostLink.status(c);
            int max = HostLink.num(st, "lightmax", 24);
            light = Math.round(max * (night ? 0.2f : 0.35f));
            warm = HostLink.num(st, "haswarmth", 0) == 1 ? Math.round(max * (night ? 0.8f : 0f)) : -1;
        }
        HostLink.cmd("light " + light);
        if (warm >= 0) HostLink.cmd("warmth " + warm);
        HostLink.cmd("status");
    }

    private static void save(Context c, boolean night) {
        Map<String, String> st = HostLink.status(c);
        String w = night ? "n" : "d";
        SharedPreferences.Editor e = sp(c).edit().putInt(w + "_light", HostLink.num(st, "light", 0));
        if (HostLink.num(st, "haswarmth", 0) == 1) e.putInt(w + "_warm", HostLink.num(st, "warmth", 0));
        e.apply();
    }

    private static String preset(Context c, boolean night) {
        SharedPreferences s = sp(c);
        String w = night ? "n" : "d";
        int l = s.getInt(w + "_light", -1);
        if (l < 0) return night ? "暗一些、偏暖（默认）" : "弱冷光（默认）";
        int wm = s.getInt(w + "_warm", -1);
        return "亮度 " + l + (wm >= 0 ? "，暖光 " + wm : "");
    }

    /** 设置里那一行的说明 */
    static String summary(Context c) {
        if (!on(c)) return "关。打开后白天、夜间各用一套亮度和暖光，到点自动换";
        return "开：" + hm(dayStart(c)) + " 起白天，" + hm(nightStart(c)) + " 起夜间";
    }

    static void dialog(final Activity a, final Runnable changed) {
        final boolean on = on(a);
        String[] items = {
            on ? "关掉自动调光" : "打开自动调光",
            "白天从几点开始：" + hm(dayStart(a)),
            "夜间从几点开始：" + hm(nightStart(a)),
            "把现在的灯光存成白天的（" + preset(a, false) + "）",
            "把现在的灯光存成夜间的（" + preset(a, true) + "）",
        };
        new VeraDialog.Builder(a).title("按时间自动调光")
            .message("到了白天 / 夜间开始的时间，自动把屏幕光换成那一段的亮度和暖光。换完以后你再手动调，到下一次换段之前不会被改回去。\n先把灯调到喜欢的样子，再点下面“存成白天 / 夜间的”。")
            .items(items, new VeraDialog.OnPick() {
                @Override public void onPick(int i) {
                    SharedPreferences s = sp(a);
                    if (i == 0) {
                        s.edit().putBoolean("on", !on).putString("applied", "").apply();
                        if (!on) tick(a, true);
                        VeraToast.show(a, on ? "自动调光已关" : "自动调光已开，已换成现在这一段的灯光");
                    } else if (i == 1 || i == 2) {
                        pickTime(a, i == 1, changed);
                        return;
                    } else {
                        save(a, i == 4);
                        VeraToast.show(a, "已存成" + (i == 4 ? "夜间" : "白天") + "的灯光");
                    }
                    if (changed != null) changed.run();
                }
            })
            .negative("关闭", null).show();
    }

    private static void pickTime(final Activity a, final boolean day, final Runnable changed) {
        final int cur = day ? dayStart(a) : nightStart(a);
        final String[] opts = new String[48];
        int sel = 0;
        for (int i = 0; i < 48; i++) { opts[i] = hm(i * 30); if (i * 30 == cur) sel = i; }
        new VeraDialog.Builder(a).title(day ? "白天从几点开始" : "夜间从几点开始")
            .items(opts, new VeraDialog.OnPick() {
                @Override public void onPick(int i) {
                    int m = i * 30;
                    int other = day ? nightStart(a) : dayStart(a);
                    if (m == other) { VeraToast.show(a, "白天和夜间不能从同一时间开始"); return; }
                    sp(a).edit().putInt(day ? "day" : "night", m).putString("applied", "").apply();
                    tick(a, true);
                    if (changed != null) changed.run();
                }
            })
            .selected(sel).dropdown()
            .negative("取消", null).show();
    }
}
