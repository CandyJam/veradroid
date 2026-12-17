package com.veradroid.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.security.MessageDigest;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/**
 * 儿童模式（功能清单 R3）：家长设 PIN；桌面只列家长选的应用；每天“玩”的时长有上限；睡前时段锁定；可以要求先读满 N 分钟才能开别的应用。
 *
 * - 阅读应用（Stats.isThirdPartyReadingApp）和我们自己的阅读器不算“玩”：不计时长、不受“先读后玩”限制；睡前时段一律锁。
 * - 计时只在桌面进程里按分钟走（HostService 的前台通知 + 每分钟一次检查）：两次检查隔了 90 秒以上（屏保 / 回 Kindle 时 Android 冻结）就不算。
 * - 拦截：前台换成不允许的应用（或超时、到睡前），马上盖一层 KidsActivity（说明原因，“回到桌面”，家长输 PIN 放行 30 分钟）。
 * - 回 Kindle 不算绕过：Kindle 原生只能看书。
 */
final class Kids {
    private Kids() { }

    static final String PREFS = "kids";
    static final long PASS_MS = 30 * 60000L;   // 家长输一次 PIN 放行多久
    private static final Handler H = new Handler(Looper.getMainLooper());

    static SharedPreferences p(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean on(Context c) { SharedPreferences s = p(c); return s.getBoolean("on", false) && s.getString("hash", null) != null; }
    static boolean hasPin(Context c) { return p(c).getString("hash", null) != null; }
    static Set<String> allowed(Context c) { return new HashSet<String>(p(c).getStringSet("apps", new HashSet<String>())); }
    static int limitMin(Context c) { return p(c).getInt("limit", 60); }           // 0 = 不限
    static int readFirstMin(Context c) { return p(c).getInt("readfirst", 0); }    // 0 = 不要求
    static int bedFrom(Context c) { return p(c).getInt("bed_from", 21 * 60 + 30); }  // 分钟；from == to 表示不锁
    static int bedTo(Context c) { return p(c).getInt("bed_to", 7 * 60); }
    static boolean bedOn(Context c) { return p(c).getBoolean("bed", true); }

    static int version;
    static void changed() { version++; }

    // ---------------------------------------------------------------- PIN

    private static String hash(String salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((salt + ":" + pin).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    static void setPin(Context c, String pin) {
        String salt = Long.toHexString(new java.security.SecureRandom().nextLong());
        p(c).edit().putString("salt", salt).putString("hash", hash(salt, pin)).putInt("fails", 0).putLong("wait_until", 0).apply();
    }

    /** 等多久才能再试（毫秒）：连错 5 次起等 1 分钟，之后每 5 次翻倍。 */
    static long waitMs(Context c) { return Math.max(0, p(c).getLong("wait_until", 0) - System.currentTimeMillis()); }

    static boolean checkPin(Context c, String pin) {
        SharedPreferences s = p(c);
        if (waitMs(c) > 0) return false;
        String h = s.getString("hash", null);
        if (h != null && PinGuard.constEq(h, hash(s.getString("salt", ""), pin == null ? "" : pin))) {
            s.edit().putInt("fails", 0).apply();
            return true;
        }
        int f = s.getInt("fails", 0) + 1;
        long w = PinGuard.lockoutMs(f);
        s.edit().putInt("fails", f).putLong("wait_until", w > 0 ? System.currentTimeMillis() + w : 0).apply();
        return false;
    }

    /** 家长输对 PIN：放行一段时间（期间不拦不计时，进设置也不再问）。 */
    static void grantPass(Context c) { p(c).edit().putLong("pass_until", System.currentTimeMillis() + PASS_MS).apply(); changed(); }
    static boolean passing(Context c) { return System.currentTimeMillis() < p(c).getLong("pass_until", 0); }
    static void endPass(Context c) { p(c).edit().putLong("pass_until", 0).apply(); changed(); }

    // ---------------------------------------------------------------- 计时

    private static int today() {
        Calendar k = Calendar.getInstance();
        return k.get(Calendar.YEAR) * 1000 + k.get(Calendar.DAY_OF_YEAR);
    }

    static long playedMs(Context c) {
        SharedPreferences s = p(c);
        return s.getInt("day", 0) == today() ? s.getLong("played", 0) : 0;
    }

    private static void addPlayed(Context c, long ms) {
        SharedPreferences s = p(c);
        int d = today();
        long cur = s.getInt("day", 0) == d ? s.getLong("played", 0) : 0;
        s.edit().putInt("day", d).putLong("played", cur + ms).apply();
    }

    static long readMsToday(Context c) { return Stats.readingMs(c, 1); }

    static boolean bedtimeNow(Context c) {
        if (!bedOn(c)) return false;
        int from = bedFrom(c), to = bedTo(c);
        if (from == to) return false;
        Calendar k = Calendar.getInstance();
        int m = k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE);
        return from < to ? m >= from && m < to : m >= from || m < to;
    }

    static String hhmm(int m) { return String.format(java.util.Locale.US, "%d:%02d", m / 60, m % 60); }

    // ---------------------------------------------------------------- 前台检查

    private static String fgPkg;
    private static boolean fgPlay;
    private static long lastTick;
    private static Context app;

    private static final Runnable TICK = new Runnable() { @Override public void run() { tick(); } };

    /** 一个应用是否“玩”：不是阅读应用。 */
    static boolean isPlay(String pkg) { return !Stats.isThirdPartyReadingApp(pkg); }

    /** 这个应用现在为什么不能开；能开返回 null。 */
    static String blockReason(Context c, String pkg) {
        if (!on(c) || passing(c)) return null;
        if (!allowed(c).contains(pkg)) return "这个应用没有被家长打开。";
        if (bedtimeNow(c)) return "现在是休息时间（" + hhmm(bedFrom(c)) + "–" + hhmm(bedTo(c)) + "）。";
        if (!isPlay(pkg)) return null;
        int rf = readFirstMin(c);
        if (rf > 0) {
            long readMin = readMsToday(c) / 60000L;
            if (readMin < rf) return "先读书 " + rf + " 分钟，再玩别的。今天已经读了 " + readMin + " 分钟。";
        }
        int lim = limitMin(c);
        if (lim > 0 && playedMs(c) >= lim * 60000L) return "今天能玩的 " + lim + " 分钟用完了，明天再来。";
        return null;
    }

    /** HostService 每次前台变化时调。 */
    static void onForeground(Context c, String pkg) {
        app = c.getApplicationContext();
        account();
        fgPkg = null; fgPlay = false;
        H.removeCallbacks(TICK);
        if (!on(c) || pkg == null || pkg.length() == 0 || pkg.equals(c.getPackageName())) return;
        if (c.getPackageManager().getLaunchIntentForPackage(pkg) == null) return;   // 输入法、系统界面、选择器之类：不管
        String why = blockReason(c, pkg);
        if (why != null) { block(c, pkg, why); return; }
        fgPkg = pkg; fgPlay = isPlay(pkg);
        lastTick = SystemClock.elapsedRealtime();
        H.postDelayed(TICK, 60000);
    }

    private static void account() {
        if (app == null || fgPkg == null || !fgPlay || lastTick == 0) return;
        long now = SystemClock.elapsedRealtime(), d = now - lastTick;
        lastTick = now;
        if (d > 0 && d <= 90000 && !passing(app)) addPlayed(app, d);
    }

    private static void tick() {
        if (app == null || fgPkg == null) return;
        account();
        String why = blockReason(app, fgPkg);
        if (why != null) { String pk = fgPkg; fgPkg = null; block(app, pk, why); return; }
        H.postDelayed(TICK, 60000);
    }

    private static void block(Context c, String pkg, String why) {
        android.util.Log.i("VeraKids", "block " + pkg + ": " + why);
        Intent it = new Intent(c, KidsActivity.class).putExtra("block", pkg).putExtra("why", why)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try { c.startActivity(it); } catch (Throwable t) { android.util.Log.w("VeraKids", "block: " + t); }
    }
}
