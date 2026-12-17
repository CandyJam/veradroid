package com.veradroid.home;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.View;

/**
 * 桌面打不开的保险（群反馈 2026-12-11：更新后“一进去就白屏，重启也没用”）。
 *
 * 桌面每次启动先记一笔“正在启动”，画出第一帧并且稳定几秒以后再划掉。连着两次启动都没划掉（中途崩溃、卡死、
 * 被用户重启）就说明桌面在某种数据 / 机型上起不来：第三次启动进“安全模式”——2.0.89 新加的那些画法
 * （首页刊头、今日小票、设计书封、借用 Kindle 字体）全部不用，退回最朴素的画法，先让桌面能打开。
 * 安全模式只在这一次运行里生效；正常打开后计数清零，下次照常尝试完整界面（真的还是坏的，会再次自动退回）。
 *
 * 计数用应用自己的私有偏好，并且 commit() 同步写盘：进程在下一行就崩掉也记得住。
 */
final class LaunchGuard {
    private LaunchGuard() { }

    private static final String TAG = "VeraHome";
    private static final String PREFS = "launch_guard";
    private static final int FAILS_FOR_SAFE = 2;
    private static final long OK_AFTER_MS = 8000;
    private static final long WINDOW_MS = 30L * 60 * 1000;   // 半小时以前没划掉的那次不算（比如那次是正常关机）

    /** 这次运行是不是安全模式；classicOnly：更严重（连着四次）时这次运行还临时改用经典风格。 */
    static volatile boolean safe, classicOnly;
    private static boolean begun, finished;

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** HomeActivity.onCreate 最前面调。 */
    static synchronized void begin(Context c) {
        if (begun) return;
        begun = true;
        try {
            SharedPreferences p = sp(c);
            long now = System.currentTimeMillis();
            int fails = p.getInt("fails", 0);
            if (now - p.getLong("t", 0) > WINDOW_MS || now < p.getLong("t", 0)) fails = 0;
            String why = p.getString("why", null);
            if (why != null) { Log.w(TAG, "launch guard: last failure " + why); p.edit().remove("why").commit(); }
            if (fails >= FAILS_FOR_SAFE) {
                safe = true;
                classicOnly = fails >= 2 * FAILS_FOR_SAFE;
                Log.w(TAG, "launch guard: " + fails + " launches in a row did not finish, safe mode for this run" + (classicOnly ? " (classic style)" : ""));
            }
            p.edit().putInt("fails", fails + 1).putLong("t", now).putBoolean("was_safe", safe).commit();
        } catch (Throwable t) { Log.w(TAG, "launch guard: " + t); }
    }

    /** 第一帧画出来以后再等几秒，没出事就算这次启动成功。另外装上崩溃记录和主线程卡死检测（见 armWatchdog）。 */
    static void watch(final Activity a) {
        try {
            final View d = a.getWindow().getDecorView();
            d.post(new Runnable() { @Override public void run() {
                d.postDelayed(new Runnable() { @Override public void run() { ok(a); } }, OK_AFTER_MS);
            } });
        } catch (Throwable t) { Log.w(TAG, "launch guard watch: " + t); }
        armWatchdog(a.getApplicationContext());
    }

    /** 记一次“没能正常用下去”（崩溃 / 卡死）：和启动没走完算同一种失败，半小时里连着两次就进安全模式。 */
    private static void fail(Context c, String why) {
        try {
            SharedPreferences p = sp(c);
            long now = System.currentTimeMillis();
            int fails = now - p.getLong("t", 0) > WINDOW_MS ? 0 : p.getInt("fails", 0);
            p.edit().putInt("fails", fails + 1).putLong("t", now).putString("why", why).commit();
        } catch (Throwable ignored) { }
    }

    private static boolean armed;
    private static final long HANG_MS = 25000;

    /**
     * 正常用的时候出事也算：桌面任何时候崩溃，或者主线程卡住 25 秒以上（墨水屏上就是一直白屏 / 点什么都没反应、
     * 下拉面板也拉不出来），记一次失败；卡死时自己退出，系统马上重新拉起桌面，连着两次就进安全模式。
     * 冻结（回 Kindle、屏保）期间线程都停着，醒来时先按“刚醒”算，不会误判成卡死。
     */
    private static synchronized void armWatchdog(final Context c) {
        if (armed) return;
        armed = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                if (t == android.os.Looper.getMainLooper().getThread()) fail(c, "crash: " + e);
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final long[] pong = { android.os.SystemClock.uptimeMillis() };
        final Runnable ping = new Runnable() { @Override public void run() { pong[0] = android.os.SystemClock.uptimeMillis(); } };
        Thread w = new Thread(new Runnable() { @Override public void run() {
            long lastTick = android.os.SystemClock.uptimeMillis();
            while (true) {
                try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
                long now = android.os.SystemClock.uptimeMillis();
                // 这个线程自己也被冻住过（回 Kindle / 屏保）：重新开始计时
                if (now - lastTick > 9000) { pong[0] = now; lastTick = now; main.post(ping); continue; }
                lastTick = now;
                if (now - pong[0] > HANG_MS) {
                    StackTraceElement[] st = android.os.Looper.getMainLooper().getThread().getStackTrace();
                    StringBuilder sb = new StringBuilder("hang:");
                    for (int i = 0; i < Math.min(6, st.length); i++) sb.append(' ').append(st[i]);
                    Log.e(TAG, "launch guard: main thread stuck " + (now - pong[0]) + " ms," + sb);
                    fail(c, sb.toString());
                    android.os.Process.killProcess(android.os.Process.myPid());
                    return;
                }
                main.post(ping);
            }
        } }, "launch-guard");
        w.setDaemon(true);
        w.start();
    }

    private static synchronized void ok(Context c) {
        if (finished) return;
        finished = true;
        try { sp(c).edit().putInt("fails", 0).commit(); } catch (Throwable ignored) { }
        if (safe) Log.w(TAG, "launch guard: safe mode run reached a stable frame");
    }
}
